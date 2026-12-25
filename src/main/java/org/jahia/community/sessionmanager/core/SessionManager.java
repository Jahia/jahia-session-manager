package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannel;
import org.jahia.community.sessionmanager.cluster.ClusterMessage;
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
    static final String REASON_ADMIN = "admin";
    static final String OUTCOME_SUCCESS = "success";
    /** The request went to the node that holds the session: that node posts the result. */
    static final String OUTCOME_REQUESTED = "requested";
    static final String OUTCOME_FAILURE = "failure";
    /** The time between two warnings about a full session list. */
    static final long FULL_WARNING_INTERVAL_MS = 10 * 60 * 1000L;
    private static final String DETAIL_NOT_REMOVED = "the session could not be removed: this node refuses it at its "
            + "next request";
    private static final String DETAIL_AT_REQUEST = "at the request of another cluster node";
    private static final String DETAIL_ROOT_ONLY = "only root can end a session of root";
    private static final String DETAIL_ROOT_UNKNOWN = "the module could not check whether the user is root";
    private static final String DETAIL_CALLER_REFUSED = "the platform refused the caller";
    /** The name of the user of a request with no signed-in user. */
    private static final String GUEST = "guest";
    /** The events that one refused caller gets in a window. */
    static final int REFUSALS_PER_CALLER = 5;
    /** The events that all the refused callers who are signed in get in a window. */
    static final int REFUSALS_OF_USERS = 60;
    /** The events that all the refused callers who are not signed in get in a window. */
    static final int REFUSALS_OF_GUESTS = 30;
    static final long REFUSAL_WINDOW_MS = 60_000L;
    /** The callers that a window counts one by one. */
    static final int REFUSAL_CALLERS = 256;
    /** The user is {@code root}, and the administrator is not. */
    private static final Refusal ROOT_ONLY = new Refusal(Status.FORBIDDEN, DETAIL_ROOT_ONLY);
    /** A fault, and not a rule: the status must not tell the administrator that the user is {@code root}. */
    private static final Refusal ROOT_UNKNOWN = new Refusal(Status.FAILED, DETAIL_ROOT_UNKNOWN);

    /** The administrator of a message that names none: the event of the node that sent it has the name. */
    private static final Actor NOT_NAMED = Actor.relayed(null, null);

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionManager.class);

    private final LocalSessionRegistry registry;
    private final SessionEnder ender;
    private final Supplier<ClusterChannel> channel;
    private final UserSessionInvalidator invalidator;
    private final AuditPublisher audit;
    private final LongSupplier clock;
    private final String node;
    private final RevokedSessions revoked = new RevokedSessions();
    private final LogThrottle fullWarning = new LogThrottle(FULL_WARNING_INTERVAL_MS);
    /** Two budgets, so that the callers who are not signed in cannot use the events of the users. */
    private final EventBudget userRefusals = new EventBudget(REFUSALS_PER_CALLER, REFUSALS_OF_USERS,
            REFUSAL_WINDOW_MS, REFUSAL_CALLERS);
    private final EventBudget guestRefusals = new EventBudget(REFUSALS_PER_CALLER, REFUSALS_OF_GUESTS,
            REFUSAL_WINDOW_MS, REFUSAL_CALLERS);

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
        if (registry.isFull() && !registry.isTracked(id)) {
            warnThatTheListIsFull(now);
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

    /**
     * Ends one session. Only {@code root} can end a session of {@code root}: the status is then
     * {@link Status#FORBIDDEN}. When the module cannot check whether the user is {@code root}, it
     * ends nothing, and the status is {@link Status#FAILED}.
     *
     * @throws IllegalArgumentException when the value is not a session reference
     */
    public TerminationResult terminateSession(String ref, Actor actor) {
        if (!SessionRefs.isRef(ref)) {
            throw new IllegalArgumentException("Not a session reference");
        }
        Optional<Tracked> local = registry.findByRef(ref);
        Optional<SessionRecord> known = local.map(Tracked::getRecord).or(() -> clusterRecord(ref));
        if (known.isEmpty()) {
            Map<String, String> event = baseEvent(actor, false);
            event.put(AuditPublisher.SESSION_REF, ref);
            event.put(AuditPublisher.OUTCOME, OUTCOME_FAILURE);
            event.put(AuditPublisher.DETAIL, "no session has this reference");
            audit.post(AuditPublisher.SESSION_TERMINATED, event);
            return new TerminationResult(Status.NOT_FOUND, 0);
        }
        SessionRecord sessionRecord = known.get();
        Optional<Refusal> refusal = refusalFor(actor, sessionRecord.getUserKey());
        if (refusal.isPresent()) {
            auditSession(actor, false, sessionRecord, OUTCOME_FAILURE, refusal.get().detail());
            return new TerminationResult(refusal.get().status(), 0);
        }
        return local.isPresent() ? endOwnSession(local.get(), actor) : requestEndOnOtherNode(sessionRecord, actor);
    }

    /**
     * Ends all the sessions of a user. Only {@code root} can end the sessions of {@code root}: the
     * status is then {@link Status#FORBIDDEN}. When the module cannot check whether the user is
     * {@code root}, it ends nothing, and the status is {@link Status#FAILED}.
     */
    public TerminationResult terminateUserSessions(String userKey, Actor actor) {
        UserIdentity user = lookup(userKey);
        if (user == null) {
            Map<String, String> event = baseEvent(actor, false);
            event.put(AuditPublisher.PATH, userKey);
            event.put(AuditPublisher.OUTCOME, OUTCOME_FAILURE);
            event.put(AuditPublisher.DETAIL, "no user has this key");
            audit.post(AuditPublisher.USER_SESSIONS_TERMINATED, event);
            return new TerminationResult(Status.NOT_FOUND, 0);
        }
        String key = user.userKey();
        Optional<Refusal> refusal = refusalFor(actor, key);
        if (refusal.isPresent()) {
            auditUser(actor, false, user, 0, OUTCOME_FAILURE, refusal.get().detail());
            return new TerminationResult(refusal.get().status(), 0);
        }
        List<SessionRecord> known = listSessions().stream()
                .filter(sessionRecord -> sessionRecord.getUserKey().equals(key)).toList();
        known.forEach(this::revoke);
        // The time of this node: the Jahia core compares it with the creation time of each session.
        boolean marked = markUser(key, clock.getAsLong());
        boolean told = broadcast(ClusterMessage.endUserSessions(key, node, actor));
        boolean allEnded = endAll(registry.findByUser(key));

        Status status = userStatus(marked, told, allEnded, known.size());
        auditUser(actor, false, user, known.size(), status == Status.TERMINATED ? OUTCOME_SUCCESS : OUTCOME_FAILURE,
                userDetail(marked, told, allEnded));
        return new TerminationResult(status, known.size());
    }

    /**
     * Posts the event of a request that ends nothing because its value has no valid form. The
     * event gives the cause and not the value.
     */
    public void auditInvalidRequest(Action action, Actor actor, String detail) {
        Map<String, String> event = baseEvent(actor, false);
        event.put(AuditPublisher.OUTCOME, OUTCOME_FAILURE);
        event.put(AuditPublisher.DETAIL, detail);
        audit.post(action.eventType, event);
    }

    /**
     * Posts the event of a request that the platform refuses before it calls the module: the
     * caller does not hold the permission of the module, or the API scope of the request does not
     * give the module. A signed-in user gets {@value #REFUSALS_PER_CALLER} such events in a minute,
     * and so does an address with no signed-in user. All the users together get
     * {@value #REFUSALS_OF_USERS}, and all the addresses {@value #REFUSALS_OF_GUESTS}. The last
     * event says so, and the next event gives the number of refusals that the module did not post.
     *
     * @param target the session reference or the user key of the request. The event holds it only
     *               when it is a session reference or the path of a user.
     */
    public void auditDeniedRequest(Action action, Actor actor, String target) {
        boolean guest = actor.name() == null || actor.name().isEmpty() || GUEST.equals(actor.name());
        // A user is one caller from every address. Without a user, the address is the caller.
        String caller = guest ? String.valueOf(actor.sourceIp()) : String.valueOf(actor.path()) + '|' + actor.name();
        EventBudget.Answer answer = (guest ? guestRefusals : userRefusals).acquire(caller, clock.getAsLong());
        if (answer.grant() == EventBudget.Grant.NONE) {
            return;
        }
        Map<String, String> event = baseEvent(actor, false);
        if (action.acceptsFromRefusedCaller(target)) {
            event.put(action.targetProperty, target);
        }
        StringBuilder detail = new StringBuilder(DETAIL_CALLER_REFUSED);
        if (answer.refusedBefore() > 0) {
            detail.append("; the module did not post ").append(answer.refusedBefore()).append(" earlier refusals");
        }
        if (answer.grant() == EventBudget.Grant.LAST_OF_CALLER) {
            detail.append("; the module posts no other refusal of this caller for up to one minute");
        } else if (answer.grant() == EventBudget.Grant.LAST_OF_ALL) {
            detail.append("; the module posts no other refusal of ").append(guest ? "a caller who is not signed in"
                    : "a signed-in caller").append(" for up to one minute");
        }
        event.put(AuditPublisher.OUTCOME, OUTCOME_FAILURE);
        event.put(AuditPublisher.DETAIL, detail.toString());
        audit.post(action.eventType, event);
    }

    /** Handles a request that a node sent to the cluster. This node may be the sender. */
    public void onClusterMessage(String text) {
        Optional<ClusterMessage> message = ClusterMessage.decode(text);
        if (message.isEmpty()) {
            // The text can come from a forged message: never log it.
            LOGGER.debug("Ignoring a cluster message that is not valid");
            return;
        }
        switch (message.get().type()) {
            case END_SESSION -> onSessionEnded(message.get());
            case REQUEST_END_SESSION -> onEndRequested(message.get());
            case END_USER_SESSIONS -> onUserSessionsEnded(message.get());
        }
    }

    /**
     * Tells whether this node reached the limit of its session list. The node then does not list
     * a new session, so the list is not complete.
     */
    public boolean isTruncated() {
        return registry.isFull();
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
        revoke(sessionRecord);
        // Another node can serve the same session: it must refuse it too.
        boolean told = broadcast(ClusterMessage.endSession(sessionRecord, node));
        boolean ended = endLocal(tracked);
        String detail = null;
        if (!ended) {
            detail = DETAIL_NOT_REMOVED;
        } else if (!told) {
            detail = "the other cluster nodes could not be told";
        }
        auditSession(actor, false, sessionRecord, ended ? OUTCOME_SUCCESS : OUTCOME_FAILURE, detail);
        return new TerminationResult(ended ? Status.TERMINATED : Status.FAILED, 1);
    }

    private TerminationResult requestEndOnOtherNode(SessionRecord sessionRecord, Actor actor) {
        revoke(sessionRecord);
        boolean sent = broadcast(ClusterMessage.requestEndSession(sessionRecord, actor));
        // The session is not ended yet: the node that holds it posts the result.
        auditSession(actor, false, sessionRecord, sent ? OUTCOME_REQUESTED : OUTCOME_FAILURE, sent
                ? "request sent to node " + sessionRecord.getNode() + ", which posts the result"
                : "the request could not be sent to node " + sessionRecord.getNode());
        return new TerminationResult(sent ? Status.REQUESTED : Status.FAILED, 1);
    }

    /**
     * Only {@code root} can end a session of {@code root}. A fault of the check is a refusal too,
     * with a status of its own: the module does not know that the user is {@code root}.
     */
    private Optional<Refusal> refusalFor(Actor actor, String userKey) {
        if (actor.isRoot()) {
            return Optional.empty();
        }
        try {
            return invalidator.isRootUser(userKey) ? Optional.of(ROOT_ONLY) : Optional.empty();
        } catch (RuntimeException e) {
            // Without an answer, the user can be root: refuse. The message can carry a path: log the class only.
            Throwable fault = e.getCause() == null ? e : e.getCause();
            LOGGER.warn("Cannot check whether a user is root, the action is refused: {}", fault.getClass().getName());
            return Optional.of(ROOT_UNKNOWN);
        }
    }

    /**
     * A node ended a session: refuse it here too. When this node also holds the session, it ends
     * the session and posts what it did. The message names no administrator.
     */
    private void onSessionEnded(ClusterMessage message) {
        revoked.revoke(message.ref(), message.creationTime(), message.maxInactiveSeconds(), clock.getAsLong());
        Optional<Tracked> tracked = registry.findByRef(message.ref());
        if (tracked.isEmpty()) {
            return;
        }
        boolean ended = endLocal(tracked.get());
        // The node that sent the message already posted the event of the administrator.
        if (!node.equals(message.node())) {
            String sender = "cluster node " + message.node() + " ended the session, which this node also held";
            auditSession(NOT_NAMED, true, tracked.get().getRecord(), ended ? OUTCOME_SUCCESS : OUTCOME_FAILURE,
                    ended ? sender : sender + "; " + DETAIL_NOT_REMOVED);
        }
    }

    /**
     * Another node asks the node that holds a session to end it. Every node refuses the session.
     * The node that the message names posts the result, so that each request has one result. Each
     * other node that also holds the session ends it, and posts what it did.
     */
    private void onEndRequested(ClusterMessage message) {
        String ref = message.ref();
        revoked.revoke(ref, message.creationTime(), message.maxInactiveSeconds(), clock.getAsLong());
        boolean isNamed = node.equals(message.node());
        Optional<Tracked> tracked = registry.findByRef(ref);
        if (tracked.isEmpty()) {
            if (isNamed) {
                auditNotHeld(message.actor(), ref);
            }
            return;
        }
        boolean ended = endLocal(tracked.get());
        String result = ended ? DETAIL_AT_REQUEST : DETAIL_NOT_REMOVED;
        auditSession(message.actor(), true, tracked.get().getRecord(), ended ? OUTCOME_SUCCESS : OUTCOME_FAILURE,
                isNamed ? result : result + "; the request names node " + message.node() + " for the session");
    }

    /**
     * Another node ends all the sessions of a user: this node ends each session of that user that
     * it holds now, and posts what it did. It compares no time, because the clock of the sender
     * can differ from its own.
     */
    private void onUserSessionsEnded(ClusterMessage message) {
        String userKey = message.userKey();
        List<Tracked> held = registry.findByUser(userKey);
        boolean allEnded = endAll(held);
        if (!allEnded && LOGGER.isErrorEnabled()) {
            LOGGER.error("This node could not end every session of {} at the request of another node",
                    AuditPublisher.quoted(userKey));
        }
        // A node that held no session has nothing to post. The node of the administrator already
        // posted the result for its own sessions.
        if (held.isEmpty() || node.equals(message.node())) {
            return;
        }
        UserIdentity user = new UserIdentity(userKey, held.get(0).getRecord().getUsername());
        auditUser(message.actor(), true, user, held.size(), allEnded ? OUTCOME_SUCCESS : OUTCOME_FAILURE, allEnded
                ? "at the request of cluster node " + message.node()
                : "this node could not remove every session at the request of another cluster node: it refuses "
                        + "them at their next request");
    }

    private Status userStatus(boolean marked, boolean told, boolean allEnded, int known) {
        if (!allEnded || (!marked && known == 0)) {
            return Status.FAILED;
        }
        if (!marked && !told && isClusterWide()) {
            // Nothing reached the other nodes: their sessions of this user stay valid.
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

    /** Refuses and ends the given sessions of this node. */
    private boolean endAll(List<Tracked> sessions) {
        boolean allEnded = true;
        for (Tracked tracked : sessions) {
            revoke(tracked.getRecord());
            allEnded &= endLocal(tracked);
        }
        return allEnded;
    }

    private void revoke(SessionRecord sessionRecord) {
        revoked.revoke(sessionRecord.getRef(), sessionRecord.getCreationTime(), sessionRecord.getMaxInactiveSeconds(),
                clock.getAsLong());
    }

    private boolean endLocal(Tracked tracked) {
        if (!ender.end(tracked)) {
            return false;
        }
        registry.forget(tracked.getId());
        retract(tracked.getRecord().getRef());
        return true;
    }

    /** One warning in each interval, and not one for each request. */
    private void warnThatTheListIsFull(long now) {
        if (fullWarning.tryAcquire(now)) {
            int listed = registry.size();
            LOGGER.warn("The session list of this node is full ({} sessions): the node does not list a new session,"
                    + " and an administrator cannot end it by its reference", listed);
        }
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
            if (LOGGER.isErrorEnabled()) {
                LOGGER.error("Cannot mark the sessions of {} as invalid: {}", AuditPublisher.quoted(userKey),
                        e.getClass().getName());
            }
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

    private Optional<SessionRecord> clusterRecord(String ref) {
        return clusterRecords().stream().filter(sessionRecord -> sessionRecord.getRef().equals(ref)).findFirst();
    }

    private void auditSession(Actor actor, boolean relayed, SessionRecord sessionRecord, String outcome,
                              String detail) {
        Map<String, String> event = baseEvent(actor, relayed);
        event.put(AuditPublisher.TARGET, sessionRecord.getUsername());
        event.put(AuditPublisher.PATH, sessionRecord.getUserKey());
        event.put(AuditPublisher.SESSION_REF, sessionRecord.getRef());
        event.put(AuditPublisher.OUTCOME, outcome);
        event.put(AuditPublisher.DETAIL, detail);
        audit.post(AuditPublisher.SESSION_TERMINATED, event);
    }

    /** The result of a request for a session that the node named in the request does not hold. */
    private void auditNotHeld(Actor actor, String ref) {
        Map<String, String> event = baseEvent(actor, true);
        clusterRecord(ref).ifPresent(sessionRecord -> {
            event.put(AuditPublisher.TARGET, sessionRecord.getUsername());
            event.put(AuditPublisher.PATH, sessionRecord.getUserKey());
        });
        event.put(AuditPublisher.SESSION_REF, ref);
        event.put(AuditPublisher.OUTCOME, OUTCOME_FAILURE);
        event.put(AuditPublisher.DETAIL, "this node does not hold the session: it refuses the session at its next "
                + "request");
        audit.post(AuditPublisher.SESSION_TERMINATED, event);
    }

    private void auditUser(Actor actor, boolean relayed, UserIdentity user, int count, String outcome,
                           String detail) {
        Map<String, String> event = baseEvent(actor, relayed);
        event.put(AuditPublisher.TARGET, user.username());
        event.put(AuditPublisher.PATH, user.userKey());
        event.put(AuditPublisher.COUNT, Integer.toString(count));
        event.put(AuditPublisher.OUTCOME, outcome);
        event.put(AuditPublisher.DETAIL, detail);
        audit.post(AuditPublisher.USER_SESSIONS_TERMINATED, event);
    }

    /**
     * @param relayed {@code true} on a node that acts on a cluster message, and not on a request:
     *                the name of the administrator then comes from the message, when it has one
     */
    private Map<String, String> baseEvent(Actor actor, boolean relayed) {
        Map<String, String> event = new HashMap<>();
        putIfKnown(event, AuditPublisher.ACTOR, actor.name());
        putIfKnown(event, AuditPublisher.ACTOR_PATH, actor.path());
        putIfKnown(event, AuditPublisher.EFFECTIVE_USER, actor.effectiveUser());
        putIfKnown(event, AuditPublisher.SOURCE_IP, actor.sourceIp());
        if (relayed) {
            event.put(AuditPublisher.RELAYED, Boolean.TRUE.toString());
        }
        event.put(AuditPublisher.TIMESTAMP, Instant.ofEpochMilli(clock.getAsLong()).toString());
        event.put(AuditPublisher.NODE, node);
        event.put(AuditPublisher.REASON, REASON_ADMIN);
        return event;
    }

    private static void putIfKnown(Map<String, String> event, String property, String value) {
        if (value != null && !value.isEmpty()) {
            event.put(property, value);
        }
    }

    /** What an administrator can ask for. */
    public enum Action {
        END_SESSION(AuditPublisher.SESSION_TERMINATED, AuditPublisher.SESSION_REF),
        END_USER_SESSIONS(AuditPublisher.USER_SESSIONS_TERMINATED, AuditPublisher.PATH);

        private final String eventType;
        private final String targetProperty;

        Action(String eventType, String targetProperty) {
            this.eventType = eventType;
            this.targetProperty = targetProperty;
        }

        private boolean acceptsFromRefusedCaller(String target) {
            return this == END_SESSION ? SessionRefs.isRef(target) : UserKeys.isUserPath(target);
        }
    }

    /**
     * Why the module ends nothing for a request.
     *
     * @param status what the administrator gets
     * @param detail the cause, for the security event
     */
    private record Refusal(Status status, String detail) {
    }
}
