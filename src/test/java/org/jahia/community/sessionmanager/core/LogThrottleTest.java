package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class LogThrottleTest {

    private static final long INTERVAL_MS = 600_000L;
    private static final long NOW = 1_800_000_000_000L;

    private final LogThrottle throttle = new LogThrottle(INTERVAL_MS);

    @Test
    public void letsTheFirstLinePass() {
        assertThat(throttle.tryAcquire(NOW)).isTrue();
    }

    @Test
    public void holdsTheNextLinesUntilTheEndOfTheInterval() {
        throttle.tryAcquire(NOW);

        assertThat(throttle.tryAcquire(NOW + 1)).isFalse();
        assertThat(throttle.tryAcquire(NOW + INTERVAL_MS - 1)).isFalse();
    }

    @Test
    public void letsOneLinePassInEachInterval() {
        throttle.tryAcquire(NOW);

        assertThat(throttle.tryAcquire(NOW + INTERVAL_MS)).isTrue();
        assertThat(throttle.tryAcquire(NOW + INTERVAL_MS + 1)).isFalse();
    }
}
