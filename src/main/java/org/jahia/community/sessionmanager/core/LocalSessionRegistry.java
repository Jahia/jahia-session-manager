package org.jahia.community.sessionmanager.core;

import javax.servlet.http.HttpSession;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The sessions of signed-in users that this node served. The session ID is the key of the map and
 * stays in memory: nothing returns it.
 */
public class LocalSessionRegistry {

    /** The time between two removals of the sessions that passed their timeout. */
    static final long PURGE_INTERVAL_MS = 60_000L;

    /** The most sessions that one node records. A node at this limit does not list a new session. */
    public static final int MAX_SESSIONS = 200_000;

    private final ConcurrentMap<String, Tracked> sessions = new ConcurrentHashMap<>();
    private final AtomicLong nextPurge = new AtomicLong();
    private final String node;
    private final int maxSessions;

    public LocalSessionRegistry(String node) {
        this(node, MAX_SESSIONS);
    }

    LocalSessionRegistry(String node, int maxSessions) {
        this.node = node;
        this.maxSessions = maxSessions;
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
        HttpSession held = holdSession ? session : null;
        purgeIfDue(now);
        return sessions.compute(id, (key, known) -> {
            if (known != null && known.getRecord().getUserKey().equals(user.userKey())) {
                return known.seenAt(now, client, session.getMaxInactiveInterval(), held);
            }
            SessionRecord sessionRecord = SessionRecord.builder().ref(SessionRefs.refOf(id)).userKey(user.userKey())
                    .username(user.username()).creationTime(session.getCreationTime()).lastAccessTime(now)
                    .maxInactiveSeconds(session.getMaxInactiveInterval()).sourceIp(client.sourceIp())
                    .userAgent(client.userAgent()).node(node).build();
            return new Tracked(id, held, sessionRecord, 0L);
        });
    }

    /**
     * Takes the right to publish a session to the cluster, at most once in each interval. Only one
     * of the requests that run at the same time for one session gets {@code true}.
     */
    public boolean claimPublication(Tracked tracked, long now, long intervalMs) {
        boolean[] claimed = {false};
        sessions.computeIfPresent(tracked.getId(), (key, known) -> {
            if (now - known.getPublishedAt() < intervalMs) {
                return known;
            }
            claimed[0] = true;
            return known.publishedAt(now);
        });
        return claimed[0];
    }

    public boolean isTracked(String sessionId) {
        return sessions.containsKey(sessionId);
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
        return sessions.values().stream().map(Tracked::getRecord).toList();
    }

    public Optional<Tracked> findByRef(String ref) {
        return sessions.values().stream().filter(tracked -> tracked.getRecord().getRef().equals(ref)).findFirst();
    }

    public List<Tracked> findByUser(String userKey) {
        return sessions.values().stream().filter(tracked -> tracked.getRecord().getUserKey().equals(userKey))
                .toList();
    }

    /** Drops the sessions that passed their timeout, once in each interval: no event tells every end. */
    private void purgeIfDue(long now) {
        long due = nextPurge.get();
        if (now >= due && nextPurge.compareAndSet(due, now + PURGE_INTERVAL_MS)) {
            sessions.values().removeIf(tracked -> tracked.getRecord().isExpiredAt(now));
        }
    }

    public int size() {
        return sessions.size();
    }

    /** @return {@code true} when the registry is at its limit: it then accepts no new session */
    public boolean isFull() {
        return sessions.size() >= maxSessions;
    }

    /** One session of this node. Immutable: each request replaces it. */
    public static final class Tracked {
        private final String id;
        private final HttpSession session;
        private final SessionRecord sessionRecord;
        private final long publishedAt;

        Tracked(String id, HttpSession session, SessionRecord sessionRecord, long publishedAt) {
            this.id = id;
            this.session = session;
            this.sessionRecord = sessionRecord;
            this.publishedAt = publishedAt;
        }

        Tracked seenAt(long now, ClientInfo client, int maxInactiveSeconds, HttpSession held) {
            SessionRecord seen = sessionRecord.seenAt(now, client.sourceIp(), client.userAgent(),
                    maxInactiveSeconds);
            return new Tracked(id, held, seen, publishedAt);
        }

        Tracked publishedAt(long now) {
            return new Tracked(id, session, sessionRecord, now);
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
            return sessionRecord;
        }

        public long getPublishedAt() {
            return publishedAt;
        }
    }
}
