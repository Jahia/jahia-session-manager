package org.jahia.community.sessionmanager.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Counts the events of one kind in a time window, for each caller and for all the callers. A
 * caller gets a fixed number of events in a window, and so do all the callers together, so the
 * size of the log does not depend on the number of requests. The first event after a window that
 * refused events gives their number.
 */
final class EventBudget {

    /** What the budget answers to a caller. */
    enum Grant {
        /** The event is posted. */
        GRANTED,
        /** The event is posted, and it is the last one of the window for this caller. */
        LAST_OF_CALLER,
        /** The event is posted, and it is the last one of the window for every caller. */
        LAST_OF_ALL,
        /** The event is not posted. */
        NONE
    }

    /**
     * @param grant         what the budget decides
     * @param refusedBefore the events that the budget refused in the earlier windows and that no
     *                      event reported yet. It is 0 when the event is not posted.
     */
    record Answer(Grant grant, int refusedBefore) {
    }

    /** The key of the callers that arrive when the window already counts its maximum of callers. */
    private static final String OTHER_CALLERS = "";

    private final int perCaller;
    private final int total;
    private final long windowMs;
    private final int maxCallers;
    private final Map<String, Integer> counts = new HashMap<>();
    private long windowStart = Long.MIN_VALUE;
    private int used;
    private int refused;
    private int refusedBefore;

    EventBudget(int perCaller, int total, long windowMs, int maxCallers) {
        this.perCaller = perCaller;
        this.total = total;
        this.windowMs = windowMs;
        this.maxCallers = maxCallers;
    }

    synchronized Answer acquire(String caller, long now) {
        if (windowStart == Long.MIN_VALUE || now - windowStart >= windowMs || now < windowStart) {
            windowStart = now;
            used = 0;
            refusedBefore += refused;
            refused = 0;
            counts.clear();
        }
        String key = counts.containsKey(caller) || counts.size() < maxCallers ? caller : OTHER_CALLERS;
        int count = counts.getOrDefault(key, 0);
        if (used >= total || count >= perCaller) {
            refused++;
            return new Answer(Grant.NONE, 0);
        }
        counts.put(key, count + 1);
        used++;
        int reported = refusedBefore;
        refusedBefore = 0;
        if (used == total) {
            return new Answer(Grant.LAST_OF_ALL, reported);
        }
        return new Answer(count + 1 == perCaller ? Grant.LAST_OF_CALLER : Grant.GRANTED, reported);
    }
}
