package org.jahia.community.sessionmanager.core;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The sessions that an administrator ended, by reference. The servlet filter refuses a session
 * of this list before the request runs.
 * <p>
 * The list closes two gaps. A request that was running when the session ended can write the
 * session back to a shared store. And a node can serve a session that it did not record yet.
 */
final class RevokedSessions {

    /** The time a node keeps the reference of an ended session. */
    static final long RETENTION_MS = 24 * 60 * 60 * 1000L;

    /** The reference of each ended session, with the time of the end. */
    private final ConcurrentMap<String, Long> revokedAt = new ConcurrentHashMap<>();

    void revoke(String ref, long now) {
        revokedAt.values().removeIf(time -> now - time >= RETENTION_MS);
        revokedAt.put(ref, now);
    }

    /**
     * @param creationTime the creation time of the session: a session that started after the end
     *                     is a new session, even if a store gave it the same ID
     */
    boolean isRevoked(String sessionId, long creationTime, long now) {
        if (sessionId == null || revokedAt.isEmpty()) {
            return false;
        }
        Long time = revokedAt.get(SessionRefs.refOf(sessionId));
        return time != null && now - time < RETENTION_MS && creationTime <= time;
    }
}
