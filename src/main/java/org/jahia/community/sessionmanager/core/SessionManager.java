package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannel;
import org.jahia.community.sessionmanager.core.LocalSessionRegistry.Tracked;
import org.jahia.community.sessionmanager.core.TerminationResult.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpSession;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Lists the sessions of the signed-in users, and ends them. */
public class SessionManager {

    /** A session that stays active is published to the cluster again after this time. */
    static final long PUBLISH_INTERVAL_MS = 60_000L;
    static final String REASON_ADMIN = "admin";
    /** The time a node keeps the reference of a session that an administrator ended. */
    static final long REVOKED_RETENTION_MS = 24 * 60 * 60 * 1000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionManager.class);

    private final LocalSessionRegistry registry;
    private final SessionEnder ender;
    private final Supplier<ClusterChannel> channel;
    private final UserSessionInvalidator invalidator;
    private final AuditPublisher audit;
    private final LongSupplier clock;
    private final String node;
    /** The references of the sessions that an administrator ended, with the time to forget each one. */
    private final ConcurrentMap<String, Long> revoked = new ConcurrentHashMap<>();

    @SuppressWarnings("java:S107") // One collaborator for each responsibility: a holder object would hide them.
    public SessionManager(LocalSessionRegistry registry, SessionEnder ender, Supplier<ClusterChannel> channel,
                          UserSessionInvalidator invalidator, AuditPublisher audit, LongSupplier clock, String node) {
        this.registry = registry;
        this.ender = ender;
        this.channel = channel;
        this.invalidator = invalidator;
        this.audit = audit;
        this.clock = clock;
        this.node = node;
    }

    /** Records a request of a signed-in user. Called for each request, so it stays cheap. */
    public void recordRequest(HttpSession session, UserIdentity user, ClientInfo client) {
        long now = clock.getAsLong();
        Tracked tracked = registry.track(session, user, client, now, !ender.isDistributed());
        ClusterChannel current = channel.get();
        if (current.isClusterWide() && now - tracked.getPublishedAt() >= PUBLISH_INTERVAL_MS) {
            current.publish(tracked.getRecord());
            registry.markPublished(tracked, now);
        }
    }

    /**
     * Tells whether an administrator ended this session. The servlet filter asks before each
     * request, and invalidates the session when the answer is yes.
     * <p>
     * This check closes two gaps. A request that was running when the session ended can write the
     * session back to a shared store. And a node can hold a session that it did not record yet.
     */
    public boolean isRevoked(String sessionId) {
        if (revoked.isEmpty() || sessionId == null) {
            return false;
        }
        Long forgetAt = revoked.get(SessionRefs.refOf(sessionId));
        return forgetAt != null && forgetAt > clock.getAsLong();
    }

    /** Called when the servlet container ends a session, for any reason. */
    public void sessionEnded(String sessionId) {
        registry.forget(sessionId).ifPresent(record -> channel.get().retract(record.getRef()));
    }

    /** The sessions of every node the module can see, the most recently used first. */
    public List<SessionRecord> listSessions() {
        long now = clock.getAsLong();
        Map<String, SessionRecord> byRef = new LinkedHashMap<>();
        for (SessionRecord record : channel.get().records()) {
            if (!record.isExpiredAt(now)) {
                byRef.put(record.getRef(), record);
            }
        }
        // This node knows its own sessions better than the shared list, which lags by up to a minute.
        for (SessionRecord record : registry.list(now)) {
            byRef.put(record.getRef(), record);
        }
        List<SessionRecord> records = new ArrayList<>(byRef.values());
        records.sort(Comparator.comparingLong(SessionRecord::getLastAccessTime).reversed());
        return records;
    }

    public TerminationResult terminateSession(String ref, Actor actor) {
        if (!SessionRefs.isRef(ref)) {
            throw new IllegalArgumentException("Not a session reference");
        }
        Optional<Tracked> local = registry.findByRef(ref);
        ClusterChannel current = channel.get();
        if (local.isPresent()) {
            boolean ended = endLocal(local.get());
            if (ended) {
                revoke(ref);
                // Another node can serve the same session: it must refuse it too.
                current.broadcast(ClusterChannel.END_SESSION + ref);
            }
            auditSession(actor, local.get().getRecord(), ended, null);
            return new TerminationResult(ended ? Status.TERMINATED : Status.FAILED, 1);
        }
        Optional<SessionRecord> remote = current.records().stream().filter(record -> record.getRef().equals(ref))
                .findFirst();
        if (remote.isPresent()) {
            revoke(ref);
            current.broadcast(ClusterChannel.END_SESSION + ref);
            auditSession(actor, remote.get(), true, "requested on node " + remote.get().getNode());
            return new TerminationResult(Status.REQUESTED, 1);
        }
        return new TerminationResult(Status.NOT_FOUND, 0);
    }

    public TerminationResult terminateUserSessions(String userKey, Actor actor) {
        UserIdentity user = userKey == null ? null : invalidator.lookup(userKey);
        if (user == null) {
            return new TerminationResult(Status.NOT_FOUND, 0);
        }
        String key = user.getUserKey();
        int known = (int) listSessions().stream().filter(record -> record.getUserKey().equals(key)).count();
        boolean refused = invalidator.invalidateSessionsBefore(key, clock.getAsLong());
        boolean allEnded = endLocalSessionsOf(key);
        channel.get().broadcast(ClusterChannel.END_USER_SESSIONS + key);

        Map<String, String> event = baseEvent(actor);
        event.put("target", user.getUsername());
        event.put("path", key);
        event.put("count", Integer.toString(known));
        event.put("outcome", refused && allEnded ? "success" : "failure");
        if (!refused) {
            event.put("detail", "the user node could not be changed: a session on a node that the module cannot "
                    + "reach stays valid, and so does a \"remember me\" cookie");
        }
        audit.post(AuditPublisher.USER_SESSIONS_TERMINATED, event);
        if (!refused && known == 0) {
            return new TerminationResult(Status.FAILED, 0);
        }
        return new TerminationResult(allEnded ? Status.TERMINATED : Status.FAILED, known);
    }

    /** Handles a request that a node sent to the cluster. This node may be the sender. */
    public void onClusterMessage(String message) {
        if (message == null) {
            return;
        }
        if (message.startsWith(ClusterChannel.END_SESSION)) {
            String ref = message.substring(ClusterChannel.END_SESSION.length());
            if (!SessionRefs.isRef(ref)) {
                return;
            }
            revoke(ref);
            registry.findByRef(ref).ifPresent(tracked -> {
                LOGGER.info("Ending session {} at the request of another node", ref);
                endLocal(tracked);
            });
        } else if (message.startsWith(ClusterChannel.END_USER_SESSIONS)) {
            endLocalSessionsOf(message.substring(ClusterChannel.END_USER_SESSIONS.length()));
        } else {
            LOGGER.debug("Ignoring an unknown cluster message");
        }
    }

    public boolean isClusterWide() {
        return channel.get().isClusterWide();
    }

    public boolean isDistributed() {
        return ender.isDistributed();
    }

    public String getNode() {
        return node;
    }

    private void revoke(String ref) {
        long now = clock.getAsLong();
        revoked.values().removeIf(forgetAt -> forgetAt <= now);
        revoked.put(ref, now + REVOKED_RETENTION_MS);
    }

    private boolean endLocalSessionsOf(String userKey) {
        boolean allEnded = true;
        for (Tracked tracked : registry.findByUser(userKey)) {
            allEnded &= endLocal(tracked);
        }
        return allEnded;
    }

    private boolean endLocal(Tracked tracked) {
        if (!ender.end(tracked)) {
            return false;
        }
        registry.forget(tracked.getId());
        channel.get().retract(tracked.getRecord().getRef());
        return true;
    }

    private void auditSession(Actor actor, SessionRecord record, boolean ended, String detail) {
        Map<String, String> event = baseEvent(actor);
        event.put("target", record.getUsername());
        event.put("path", record.getUserKey());
        event.put("sessionRef", record.getRef());
        event.put("outcome", ended ? "success" : "failure");
        event.put("detail", detail);
        audit.post(AuditPublisher.SESSION_TERMINATED, event);
    }

    private Map<String, String> baseEvent(Actor actor) {
        Map<String, String> event = new HashMap<>();
        event.put("actor", actor.getName());
        event.put("effectiveUser", actor.getEffectiveUser());
        event.put("sourceIp", actor.getSourceIp());
        event.put("timestamp", Instant.ofEpochMilli(clock.getAsLong()).toString());
        event.put("node", node);
        event.put("reason", REASON_ADMIN);
        return event;
    }
}
