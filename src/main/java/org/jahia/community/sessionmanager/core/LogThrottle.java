package org.jahia.community.sessionmanager.core;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lets one log line pass in each interval. A condition that each request meets, such as a full
 * list, must not write one line for each request.
 */
final class LogThrottle {

    private final long intervalMs;
    private final AtomicLong nextAllowed = new AtomicLong(Long.MIN_VALUE);

    LogThrottle(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    /**
     * @return {@code true} for one caller in each interval: that caller writes the log line
     */
    boolean tryAcquire(long now) {
        long due = nextAllowed.get();
        return now >= due && nextAllowed.compareAndSet(due, now + intervalMs);
    }
}
