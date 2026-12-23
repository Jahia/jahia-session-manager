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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Lists the sessions of the signed-in users, and ends them.
 * <p>
 * A fault of the cluster never stops an action: the module ends what it can on this node, and the
 * security event states what it could not do.
 */
public class SessionManager {

    /** A session that stays active is published to the cluster again after this time. */
    static final long PUBLISH_INTERVAL_MS = 60_000L;
    /** The most sessions that one node records. A node above this limit does not list new sessions. */
    static final int MAX_TRACKED_SESSIONS = 200_000;
    static final String REASON_ADMIN = "admin";
    private static final String OUTCOME_SUCCESS = "success";
    private static final String OUTCOME_FAILURE = "failure";
    /** The event property that holds the outcome of the action. */
    private static final String PROPERTY_OUTCOME = "outcome";
    /** The event property that tells what the module could not do, or where the request went. */
    private static final String PROPERTY_DETAIL = "detail";
    private static final int MAX_ACTOR_LENGTH = 256;

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionManager.class);

    private final LocalSessionRegistry registry;
    private final SessionEnder ender;
    private final Supplier<ClusterChannel> channel;
    private final UserSessionInvalidator invalidator;
    private final AuditPublisher audit;
    private final LongSupplier clock;
    private final String node;
    private final RevokedSessions revoked = new RevokedSessions();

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
        String id = session.getId();
        if (revoked.isRevoked(id, session.getCreationTime(), now)) {
            return;
        }
        if (registry.size() >= MAX_TRACKED_SESSIONS && !registry.isTracked(id)) {
            LOGGER.debug("The session list is full: a new session is not recorded");
            return;
        }
        Tracked tracked = registry.track(session, user, client, now, !ender.isDistributed());
        // The slot is taken before the publication, so a cluster fault costs one attempt each minute.
        if (channel.get().isClusterWide() && registry.claimPublication(tracked, now, PUBLISH_INTERVAL_MS)) {
            publish(tracked.getRecord());
        }
    }

    /**
     * Tells whether an administrator ended this session. The servlet filter asks before each
     * request, and invalidates the session when the answer is yes.
     */
    public boolean isRevoked(String sessionId, long creationTime) {
        return revoked.isRevoked(sessionId, creationTime, clock.getAsLong());
    }

    /** Called when the servlet container ends a session, for any reason. */
    public void sessionEnded(String sessionId) {
        registry.forget(sessionId).ifPresent(sessionRecord -> retract(sessionRecord.getRef()));
    }

    /** The sessions of every node the module can see, the most recently used first. */
    public List<SessionRecord> listSessions() {
        long now = clock.getAsLong();
        Map<String, SessionRecord> byRef = new LinkedHashMap<>();
        List<SessionRecord> all = new ArrayList<>(clusterRecords());
        all.addAll(registry.list(now));
        for (SessionRecord sessionRecord : all) {
            if (!sessionRecord.isExpiredAt(now)) {
                // Two nodes can serve one session: the node that served it last knows it best.
                byRef.merge(sessionRecord.getRef(), sessionRecord,
                        (known, other) -> other.getLastAccessTime() >= known.getLastAccessTime() ? other : known);
            }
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
        if (local.isPresent()) {
            return endOwnSession(local.get(), actor);
        }
        Optional<SessionRecord> remote = clusterRecords().stream()
                .filter(sessionRecord -> sessionRecord.getRef().equals(ref)).findFirst();
        if (remote.isPresent()) {
            return requestEndOnOtherNode(remote.get(), actor);
        }
        Map<String, String> event = baseEvent(actor.name(), actor);
        event.put("sessionRef", ref);
        event.put(PROPERTY_OUTCOME, OUTCOME_FAILURE);
        event.put(PROPERTY_DETAIL, "no session has this reference");
        audit.post(AuditPublisher.SESSION_TERMINATED, event);
        return new TerminationResult(Status.NOT_FOUND, 0);
    }

    public TerminationResult terminateUserSessions(String userKey, Actor actor) {
        UserIdentity user = lookup(userKey);
        if (user == null) {
            Map<String, String> event = baseEvent(actor.name(), actor);
            event.put("path", userKey);
            event.put(PROPERTY_OUTCOME, OUTCOME_FAILURE);
            event.put(PROPERTY_DETAIL, "no user has this key");
            audit.post(AuditPublisher.USER_SESSIONS_TERMINATED, event);
            return new TerminationResult(Status.NOT_FOUND, 0);
        }
        long now = clock.getAsLong();
        String key = user.userKey();
        List<SessionRecord> known = listSessions().stream()
                .filter(sessionRecord -> sessionRecord.getUserKey().equals(key)).toList();
        known.forEach(sessionRecord -> revoked.revoke(sessionRecord.getRef(), now));
        boolean marked = markUser(key, now);
        boolean told = broadcast(ClusterChannel.END_USER_SESSIONS + now + ClusterChannel.SEPARATOR + key);
        boolean allEnded = endLocalSessionsOf(key, now);

        Status status = userStatus(marked, allEnded, known.size());
        Map<String, String> event = baseEvent(actor.name(), actor);
        event.put("target", user.username());
        event.put("path", key);
        event.put("count", Integer.toString(known.size()));
        event.put(PROPERTY_OUTCOME, status == Status.TERMINATED ? OUTCOME_SUCCESS : OUTCOME_FAILURE);
        event.put(PROPERTY_DETAIL, userDetail(marked, told, allEnded));
        audit.post(AuditPublisher.USER_SESSIONS_TERMINATED, event);
        return new TerminationResult(status, known.size());
    }

    /** Handles a request that a node sent to the cluster. This node may be the sender. */
    public void onClusterMessage(String message) {
        if (message == null) {
            return;
        }
        if (message.startsWith(ClusterChannel.END_SESSION)) {
            onSessionEnded(message.substring(ClusterChannel.END_SESSION.length()));
        } else if (message.startsWith(ClusterChannel.REQUEST_END_SESSION)) {
            onEndRequested(message.substring(ClusterChannel.REQUEST_END_SESSION.length()));
        } else if (message.startsWith(ClusterChannel.END_USER_SESSIONS)) {
            onUserSessionsEnded(message.substring(ClusterChannel.END_USER_SESSIONS.length()));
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

    private TerminationResult endOwnSession(Tracked tracked, Actor actor) {
        SessionRecord sessionRecord = tracked.getRecord();
        // Refuse the session first: this node then refuses it even if the session cannot be removed.
        revoked.revoke(sessionRecord.getRef(), clock.getAsLong());
        // Another node can serve the same session: it must refuse it too.
        boolean told = broadcast(ClusterChannel.END_SESSION + sessionRecord.getRef());
        boolean ended = endLocal(tracked);
        String detail = null;
        if (!ended) {
            detail = "the session could not be removed: this node refuses it at its next request";
        } else if (!told) {
            detail = "the other cluster nodes could not be told";
        }
        auditSession(actor.name(), actor, sessionRecord, ended, detail);
        return new TerminationResult(ended ? Status.TERMINATED : Status.FAILED, 1);
    }

    private TerminationResult requestEndOnOtherNode(SessionRecord sessionRecord, Actor actor) {
        revoked.revoke(sessionRecord.getRef(), clock.getAsLong());
        boolean sent = broadcast(ClusterChannel.REQUEST_END_SESSION + sessionRecord.getRef() + ClusterChannel.SEPARATOR
                + actor.name());
        auditSession(actor.name(), actor, sessionRecord, sent, sent
                ? "request sent to node " + sessionRecord.getNode() + ", which posts the result"
                : "the request could not be sent to node " + sessionRecord.getNode());
        return new TerminationResult(sent ? Status.REQUESTED : Status.FAILED, 1);
    }

    /** Another node ended a session: refuse it here too, and drop it from the list. */
    private void onSessionEnded(String ref) {
        if (!SessionRefs.isRef(ref)) {
            return;
        }
        revoked.revoke(ref, clock.getAsLong());
        registry.findByRef(ref).ifPresent(this::endLocal);
    }

    /** Another node asks the node that holds a session to end it, and to post the result. */
    private void onEndRequested(String payload) {
        int refLength = SessionRefs.REF_LENGTH;
        String ref = payload.length() >= refLength ? payload.substring(0, refLength) : payload;
        if (!SessionRefs.isRef(ref)) {
            return;
        }
        revoked.revoke(ref, clock.getAsLong());
        Optional<Tracked> tracked = registry.findByRef(ref);
        if (tracked.isEmpty()) {
            return;
        }
        String actorName = payload.length() > refLength + 1 ? payload.substring(refLength + 1) : "";
        if (actorName.length() > MAX_ACTOR_LENGTH) {
            actorName = actorName.substring(0, MAX_ACTOR_LENGTH);
        }
        boolean ended = endLocal(tracked.get());
        auditSession(actorName, null, tracked.get().getRecord(), ended, "at the request of another cluster node");
    }

    private void onUserSessionsEnded(String payload) {
        int separator = payload.indexOf(ClusterChannel.SEPARATOR);
        if (separator <= 0) {
            return;
        }
        long cutOff;
        try {
            cutOff = Long.parseLong(payload.substring(0, separator));
        } catch (NumberFormatException e) {
            return;
        }
        String userKey = payload.substring(separator + 1);
        if (!endLocalSessionsOf(userKey, cutOff) && LOGGER.isErrorEnabled()) {
            LOGGER.error("This node could not end every session of {} at the request of another node",
                    AuditPublisher.singleLine(userKey));
        }
    }

    private static Status userStatus(boolean marked, boolean allEnded, int known) {
        if (!allEnded || (!marked && known == 0)) {
            return Status.FAILED;
        }
        return marked ? Status.TERMINATED : Status.PARTIAL;
    }

    private static String userDetail(boolean marked, boolean told, boolean allEnded) {
        List<String> parts = new ArrayList<>();
        if (!marked) {
            parts.add("the user node could not be changed: a session that the module does not know stays valid, "
                    + "and so does a \"remember me\" cookie");
        }
        if (!allEnded) {
            parts.add("this node could not remove every session");
        }
        if (!told) {
            parts.add("the other cluster nodes could not be told");
        }
        return String.join("; ", parts);
    }

    /** Ends the sessions of a user that this node holds and that started at the cut-off time or before. */
    private boolean endLocalSessionsOf(String userKey, long cutOff) {
        boolean allEnded = true;
        for (Tracked tracked : registry.findByUser(userKey)) {
            if (tracked.getRecord().getCreationTime() <= cutOff) {
                revoked.revoke(tracked.getRecord().getRef(), clock.getAsLong());
                allEnded &= endLocal(tracked);
            }
        }
        return allEnded;
    }

    private boolean endLocal(Tracked tracked) {
        if (!ender.end(tracked)) {
            return false;
        }
        registry.forget(tracked.getId());
        retract(tracked.getRecord().getRef());
        return true;
    }

    private UserIdentity lookup(String userKey) {
        if (userKey == null) {
            return null;
        }
        try {
            return invalidator.lookup(userKey);
        } catch (RuntimeException e) {
            LOGGER.warn("Cannot look up a user: {}", e.getClass().getName());
            return null;
        }
    }

    private boolean markUser(String userKey, long now) {
        try {
            return invalidator.invalidateSessionsBefore(userKey, now);
        } catch (RuntimeException e) {
            LOGGER.error("Cannot mark the sessions of {} as invalid: {}", userKey, e.getClass().getName());
            return false;
        }
    }

    private void publish(SessionRecord sessionRecord) {
        try {
            channel.get().publish(sessionRecord);
        } catch (RuntimeException e) {
            LOGGER.debug("Cannot publish a session to the cluster: {}", e.getClass().getName());
        }
    }

    private void retract(String ref) {
        try {
            channel.get().retract(ref);
        } catch (RuntimeException e) {
            LOGGER.debug("Cannot remove a session from the shared list: {}", e.getClass().getName());
        }
    }

    private boolean broadcast(String message) {
        try {
            channel.get().broadcast(message);
            return true;
        } catch (RuntimeException e) {
            LOGGER.error("Cannot send a request to the other cluster nodes: {}", e.getClass().getName());
            return false;
        }
    }

    private Collection<SessionRecord> clusterRecords() {
        try {
            return channel.get().records();
        } catch (RuntimeException e) {
            LOGGER.warn("Cannot read the shared session list, the list covers this node only: {}",
                    e.getClass().getName());
            return Collections.emptyList();
        }
    }

    private void auditSession(String actorName, Actor actor, SessionRecord sessionRecord, boolean ended,
                              String detail) {
        Map<String, String> event = baseEvent(actorName, actor);
        event.put("target", sessionRecord.getUsername());
        event.put("path", sessionRecord.getUserKey());
        event.put("sessionRef", sessionRecord.getRef());
        event.put(PROPERTY_OUTCOME, ended ? OUTCOME_SUCCESS : OUTCOME_FAILURE);
        event.put(PROPERTY_DETAIL, detail);
        audit.post(AuditPublisher.SESSION_TERMINATED, event);
    }

    /**
     * @param actor the administrator, or {@code null} on a node that acts for another node and
     *              knows the name only
     */
    private Map<String, String> baseEvent(String actorName, Actor actor) {
        Map<String, String> event = new HashMap<>();
        event.put("actor", actorName);
        if (actor != null) {
            event.put("effectiveUser", actor.effectiveUser());
            event.put("sourceIp", actor.sourceIp());
        }
        event.put("timestamp", Instant.ofEpochMilli(clock.getAsLong()).toString());
        event.put("node", node);
        event.put("reason", REASON_ADMIN);
        return event;
    }
}
