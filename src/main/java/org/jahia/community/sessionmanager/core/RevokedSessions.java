package org.jahia.community.sessionmanager.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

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
 */
final class RevokedSessions {

    /** The shortest time a node keeps the reference of an ended session after it last saw the session. */
    static final long MIN_RETENTION_MS = 24 * 60 * 60 * 1000L;
    /** The longest time, which is also the time for a session with no timeout. */
    static final long MAX_RETENTION_MS = 30 * MIN_RETENTION_MS;
    /** The most references that one node keeps. Above this limit, the oldest reference goes. */
    static final int MAX_ENTRIES = 100_000;
    /** The time between two removals of the references that passed their retention time. */
    static final long PURGE_INTERVAL_MS = 60_000L;
    private static final long FULL_WARNING_INTERVAL_MS = 10 * 60 * 1000L;
    private static final long MILLIS_PER_SECOND = 1000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(RevokedSessions.class);

    private final ConcurrentMap<String, Revocation> revocations = new ConcurrentHashMap<>();
    /** The references in the order of their arrival, to find the oldest one without a scan. */
    private final Queue<String> oldestFirst = new ConcurrentLinkedQueue<>();
    private final AtomicLong nextPurge = new AtomicLong(Long.MIN_VALUE);
    private final LogThrottle fullWarning = new LogThrottle(FULL_WARNING_INTERVAL_MS);
    private final int maxEntries;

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
        purgeIfDue(now);
        long retentionMs = retentionOf(maxInactiveSeconds);
        Revocation added = new Revocation(sessionCreationTime, retentionMs, now + retentionMs);
        if (revocations.putIfAbsent(ref, added) != null) {
            revocations.merge(ref, added, Revocation::mergedWith);
            return;
        }
        oldestFirst.add(ref);
        dropOldestAboveLimit(now);
    }

    /**
     * Tells whether the session is one that ended. A session that the node still sees keeps its
     * reference in the list for a full retention time again, so a session that could not be
     * removed stays refused for as long as a client uses it.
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
        revocations.computeIfPresent(ref, (key, known) -> known.seenAt(now));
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

    /** Drops the references that passed their retention time, once in each interval. */
    private void purgeIfDue(long now) {
        long due = nextPurge.get();
        if (now >= due && nextPurge.compareAndSet(due, now + PURGE_INTERVAL_MS)) {
            revocations.values().removeIf(revocation -> revocation.isExpiredAt(now));
            oldestFirst.removeIf(ref -> !revocations.containsKey(ref));
        }
    }

    private void dropOldestAboveLimit(long now) {
        while (revocations.size() > maxEntries) {
            String oldest = oldestFirst.poll();
            if (oldest == null) {
                return;
            }
            if (revocations.remove(oldest) != null && fullWarning.tryAcquire(now)) {
                LOGGER.warn("The list of the ended sessions is full ({} references): the oldest reference is dropped,"
                        + " and this node no longer refuses that session", maxEntries);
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
