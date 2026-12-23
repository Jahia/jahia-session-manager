package org.jahia.community.sessionmanager.core;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;

/**
 * The sessions of signed-in users that this node served. The session ID is the key of the map and
 * stays in memory: nothing returns it.
 */
public class LocalSessionRegistry {

    private final ConcurrentMap<String, Tracked> sessions = new ConcurrentHashMap<>();
    private final String node;

    public LocalSessionRegistry(String node) {
        this.node = node;
    }

    /**
     * Records a request of a signed-in user.
     *
     * @param holdSession {@code true} to keep the session object, which is right only when the
     *                    object lives as long as the session: see {@link SessionEnder}
     * @return the tracked session, with its updated record
     */
    public Tracked track(HttpSession session, UserIdentity user, ClientInfo client, long now, boolean holdSession) {
        String id = session.getId();
        return sessions.compute(id, (key, known) -> {
            if (known != null && known.getRecord().getUserKey().equals(user.getUserKey())) {
                return known.seenAt(now, client, session.getMaxInactiveInterval());
            }
            SessionRecord record = SessionRecord.builder().ref(SessionRefs.refOf(id)).userKey(user.getUserKey())
                    .username(user.getUsername()).creationTime(session.getCreationTime()).lastAccessTime(now)
                    .maxInactiveSeconds(session.getMaxInactiveInterval()).sourceIp(client.getSourceIp())
                    .userAgent(client.getUserAgent()).node(node).build();
            return new Tracked(id, holdSession ? session : null, record, 0L);
        });
    }

    /** Keeps the time of the last publication to the cluster. */
    public void markPublished(Tracked tracked, long now) {
        sessions.computeIfPresent(tracked.getId(), (key, known) -> known.publishedAt(now));
    }

    /**
     * @return the record of the session that ended, if this node tracked it
     */
    public Optional<SessionRecord> forget(String sessionId) {
        return Optional.ofNullable(sessions.remove(sessionId)).map(Tracked::getRecord);
    }

    /** Lists the sessions, and drops the sessions that passed their timeout. */
    public List<SessionRecord> list(long now) {
        sessions.values().removeIf(tracked -> tracked.getRecord().isExpiredAt(now));
        return sessions.values().stream().map(Tracked::getRecord).collect(Collectors.toList());
    }

    public Optional<Tracked> findByRef(String ref) {
        return sessions.values().stream().filter(tracked -> tracked.getRecord().getRef().equals(ref)).findFirst();
    }

    public List<Tracked> findByUser(String userKey) {
        return new ArrayList<>(sessions.values().stream()
                .filter(tracked -> tracked.getRecord().getUserKey().equals(userKey)).collect(Collectors.toList()));
    }

    public int size() {
        return sessions.size();
    }

    /** One session of this node. Immutable: each request replaces it. */
    public static final class Tracked {
        private final String id;
        private final HttpSession session;
        private final SessionRecord record;
        private final long publishedAt;

        Tracked(String id, HttpSession session, SessionRecord record, long publishedAt) {
            this.id = id;
            this.session = session;
            this.record = record;
            this.publishedAt = publishedAt;
        }

        Tracked seenAt(long now, ClientInfo client, int maxInactiveSeconds) {
            return new Tracked(id, session,
                    record.seenAt(now, client.getSourceIp(), client.getUserAgent(), maxInactiveSeconds), publishedAt);
        }

        Tracked publishedAt(long now) {
            return new Tracked(id, session, record, now);
        }

        /** The session ID. Never show, log or send it. */
        String getId() {
            return id;
        }

        /** @return the session object, or {@code null} when a shared store holds the session */
        HttpSession getSession() {
            return session;
        }

        public SessionRecord getRecord() {
            return record;
        }

        public long getPublishedAt() {
            return publishedAt;
        }
    }
}
