package org.jahia.community.sessionmanager.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The sessions that an administrator ended, by reference. The servlet filter refuses a session
 * of this list before the request runs.
 * <p>
 * The list closes two gaps. A request that was running when the session ended can write the
 * session back to a shared store. And a node can serve a session that it did not record yet.
 * <p>
 * The list never compares the clock of this node with a time of another node. It compares the
 * creation time of a session with the creation time of the session that ended: one value, which
 * one clock gave.
 * <p>
 * A request reads the list without a lock. A change of the list takes a lock: the end of a
 * session, and a request with an ended session. Both are rare.
 */
final class RevokedSessions {

    /** The shortest time a node keeps the reference of an ended session after it last saw the session. */
    static final long MIN_RETENTION_MS = 24 * 60 * 60 * 1000L;
    /** The longest time, which is also the time for a session with no timeout. */
    static final long MAX_RETENTION_MS = 30 * MIN_RETENTION_MS;
    /** The most references that one node keeps. Above this limit, the reference seen least recently goes. */
    static final int MAX_ENTRIES = 100_000;
    /** The time between two removals of the references that passed their retention time. */
    static final long PURGE_INTERVAL_MS = 60_000L;
    private static final long FULL_WARNING_INTERVAL_MS = 10 * 60 * 1000L;
    private static final long MILLIS_PER_SECOND = 1000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(RevokedSessions.class);

    private final ConcurrentMap<String, Revocation> revocations = new ConcurrentHashMap<>();
    /** Guards each change of the list, so that the two collections always hold the same references. */
    private final Object changeLock = new Object();
    /**
     * The references, the one that the node saw least recently first. The node sees a reference
     * when the session ends, and at each request with that session.
     */
    private final Set<String> leastRecentlySeenFirst = new LinkedHashSet<>();
    private final LogThrottle fullWarning = new LogThrottle(FULL_WARNING_INTERVAL_MS);
    private final int maxEntries;
    /** The time of the next removal of the expired references. */
    private long nextPurge = Long.MIN_VALUE;

    RevokedSessions() {
        this(MAX_ENTRIES);
    }

    RevokedSessions(int maxEntries) {
        this.maxEntries = maxEntries;
    }

    /**
     * @param sessionCreationTime the creation time of the session that ended
     * @param maxInactiveSeconds  the timeout of that session, zero or less for no timeout
     */
    void revoke(String ref, long sessionCreationTime, int maxInactiveSeconds, long now) {
        long retentionMs = retentionOf(maxInactiveSeconds);
        Revocation added = new Revocation(sessionCreationTime, retentionMs, now + retentionMs);
        synchronized (changeLock) {
            purgeIfDue(now);
            revocations.merge(ref, added, Revocation::mergedWith);
            markAsSeen(ref);
            dropLeastRecentlySeenAboveLimit(now);
        }
    }

    /**
     * Tells whether the session is one that ended. A session that the node still sees keeps its
     * reference in the list for a full retention time again, and its reference is the last one to
     * go when the list is full. A session that could not be removed therefore stays refused for
     * as long as a client uses it.
     *
     * @param creationTime the creation time of the session: a session that started after the
     *                     ended one is a new session, even if a store gave it the same ID
     */
    boolean isRevoked(String sessionId, long creationTime, long now) {
        if (sessionId == null || revocations.isEmpty()) {
            return false;
        }
        String ref = SessionRefs.refOf(sessionId);
        Revocation revocation = revocations.get(ref);
        if (revocation == null || !revocation.covers(creationTime, now)) {
            return false;
        }
        synchronized (changeLock) {
            // Another thread can have dropped the reference since the read above.
            if (revocations.computeIfPresent(ref, (key, known) -> known.seenAt(now)) != null) {
                markAsSeen(ref);
            }
        }
        return true;
    }

    int size() {
        return revocations.size();
    }

    /** The longer of one day and the timeout of the session, with an upper limit. */
    static long retentionOf(int maxInactiveSeconds) {
        if (maxInactiveSeconds <= 0) {
            return MAX_RETENTION_MS;
        }
        return Math.min(MAX_RETENTION_MS, Math.max(MIN_RETENTION_MS, maxInactiveSeconds * MILLIS_PER_SECOND));
    }

    /** Moves the reference to the end of the order. The caller holds the lock. */
    private void markAsSeen(String ref) {
        leastRecentlySeenFirst.remove(ref);
        leastRecentlySeenFirst.add(ref);
    }

    /**
     * Drops the references that passed their retention time, once in each interval. The caller
     * holds the lock.
     */
    private void purgeIfDue(long now) {
        if (now < nextPurge) {
            return;
        }
        nextPurge = now + PURGE_INTERVAL_MS;
        revocations.values().removeIf(revocation -> revocation.isExpiredAt(now));
        leastRecentlySeenFirst.removeIf(ref -> !revocations.containsKey(ref));
    }

    /** The caller holds the lock. */
    private void dropLeastRecentlySeenAboveLimit(long now) {
        Iterator<String> leastRecentlySeen = leastRecentlySeenFirst.iterator();
        while (revocations.size() > maxEntries && leastRecentlySeen.hasNext()) {
            revocations.remove(leastRecentlySeen.next());
            leastRecentlySeen.remove();
            if (fullWarning.tryAcquire(now)) {
                LOGGER.warn("The list of the ended sessions is full ({} references): the reference that this node saw"
                        + " least recently is dropped, and this node no longer refuses that session", maxEntries);
            }
        }
    }

    /**
     * @param sessionCreationTime the creation time of the session that ended
     * @param retentionMs         the time to keep the reference after the node last saw the session
     * @param expiresAt           the time at which the reference leaves the list
     */
    private record Revocation(long sessionCreationTime, long retentionMs, long expiresAt) {

        boolean isExpiredAt(long now) {
            return now >= expiresAt;
        }

        boolean covers(long creationTime, long now) {
            return !isExpiredAt(now) && creationTime <= sessionCreationTime;
        }

        Revocation seenAt(long now) {
            return new Revocation(sessionCreationTime, retentionMs, Math.max(expiresAt, now + retentionMs));
        }

        Revocation mergedWith(Revocation other) {
            return new Revocation(Math.max(sessionCreationTime, other.sessionCreationTime),
                    Math.max(retentionMs, other.retentionMs), Math.max(expiresAt, other.expiresAt));
        }
    }
}
