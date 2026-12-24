package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

public class RevokedSessionsTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long CREATED = NOW - 5_000L;
    private static final int HALF_AN_HOUR = 1800;
    private static final int TWO_DAYS = 2 * 24 * 60 * 60;
    private static final long ONE_DAY_MS = RevokedSessions.MIN_RETENTION_MS;

    private final RevokedSessions revoked = new RevokedSessions();

    private static String refOf(String sessionId) {
        return SessionRefs.refOf(sessionId);
    }

    @Test
    public void refusesTheSessionThatEndedAndNoOther() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED, NOW)).isTrue();
        assertThat(revoked.isRevoked("id-2", CREATED, NOW)).isFalse();
        assertThat(revoked.isRevoked(null, CREATED, NOW)).isFalse();
    }

    @Test
    public void acceptsANewSessionThatAStoreGaveTheSameId() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED + 1, NOW)).isFalse();
    }

    @Test
    public void refusesASessionWhateverTheClockOfTheNodeThatCreatedIt() {
        // The creation time comes from a clock that is one hour ahead of the clock of this node.
        long ahead = NOW + 3_600_000L;

        revoked.revoke(refOf("id-1"), ahead, HALF_AN_HOUR, NOW);

        assertThat(revoked.isRevoked("id-1", ahead, NOW)).isTrue();
    }

    @Test
    public void keepsAReferenceForOneDayWhenTheTimeoutIsShorter() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED, NOW + ONE_DAY_MS)).isFalse();
    }

    @Test
    public void keepsAReferenceForTheTimeoutOfTheSessionWhenItIsLongerThanOneDay() {
        revoked.revoke(refOf("id-1"), CREATED, TWO_DAYS, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED, NOW + 2 * ONE_DAY_MS)).isFalse();
        assertThat(RevokedSessions.retentionOf(TWO_DAYS)).isEqualTo(2 * ONE_DAY_MS);
    }

    @Test
    public void stillRefusesASessionWithALongTimeoutAfterOneDay() {
        revoked.revoke(refOf("id-1"), CREATED, TWO_DAYS, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED, NOW + ONE_DAY_MS + 1)).isTrue();
    }

    @Test
    public void keepsAReferenceForTheUpperLimitWhenTheSessionHasNoTimeout() {
        assertThat(RevokedSessions.retentionOf(0)).isEqualTo(RevokedSessions.MAX_RETENTION_MS);
        assertThat(RevokedSessions.retentionOf(-1)).isEqualTo(RevokedSessions.MAX_RETENTION_MS);
        assertThat(RevokedSessions.retentionOf(Integer.MAX_VALUE)).isEqualTo(RevokedSessions.MAX_RETENTION_MS);
        assertThat(RevokedSessions.retentionOf(HALF_AN_HOUR)).isEqualTo(ONE_DAY_MS);
    }

    @Test
    public void keepsRefusingASessionThatAClientStillUses() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        long almostOneDayLater = NOW + ONE_DAY_MS - 1;

        // The session could not be removed, and a client sends a request with it.
        assertThat(revoked.isRevoked("id-1", CREATED, almostOneDayLater)).isTrue();

        assertThat(revoked.isRevoked("id-1", CREATED, almostOneDayLater + ONE_DAY_MS - 1)).isTrue();
        assertThat(revoked.isRevoked("id-1", CREATED, almostOneDayLater + 3 * ONE_DAY_MS)).isFalse();
    }

    @Test
    public void keepsTheLongestRetentionWhenASessionEndsTwice() {
        revoked.revoke(refOf("id-1"), CREATED, TWO_DAYS, NOW);
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW + 1);

        assertThat(revoked.size()).isEqualTo(1);
        assertThat(revoked.isRevoked("id-1", CREATED, NOW + ONE_DAY_MS + 1)).isTrue();
    }

    @Test
    public void dropsTheOldestReferenceAboveItsLimit() {
        RevokedSessions small = new RevokedSessions(2);

        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, NOW);

        assertThat(small.size()).isEqualTo(2);
        assertThat(small.isRevoked("id-1", CREATED, NOW)).isFalse();
        assertThat(small.isRevoked("id-2", CREATED, NOW)).isTrue();
        assertThat(small.isRevoked("id-3", CREATED, NOW)).isTrue();
    }

    @Test
    public void keepsAReferenceThatIsStillPresentedWhenTheListIsFull() {
        RevokedSessions small = new RevokedSessions(2);
        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW + 1);
        // The first session could not be removed, and a client still sends requests with it.
        small.isRevoked("id-1", CREATED, NOW + 2);

        small.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, NOW + 3);

        assertThat(small.size()).isEqualTo(2);
        assertThat(small.isRevoked("id-1", CREATED, NOW + 4)).isTrue();
        assertThat(small.isRevoked("id-2", CREATED, NOW + 4)).isFalse();
        assertThat(small.isRevoked("id-3", CREATED, NOW + 4)).isTrue();
    }

    @Test
    public void dropsTheReferenceThatItSawLeastRecentlyAmongThoseThatItSaw() {
        RevokedSessions small = new RevokedSessions(2);
        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW + 1);
        small.isRevoked("id-2", CREATED, NOW + 2);
        small.isRevoked("id-1", CREATED, NOW + 3);

        small.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, NOW + 4);

        assertThat(small.isRevoked("id-1", CREATED, NOW + 5)).isTrue();
        assertThat(small.isRevoked("id-2", CREATED, NOW + 5)).isFalse();
    }

    @Test
    public void keepsAReferenceThatIsStillPresentedWhileManyOtherSessionsEnd() {
        RevokedSessions small = new RevokedSessions(3);
        small.revoke(refOf("still-used"), CREATED, HALF_AN_HOUR, NOW);

        for (int i = 1; i <= 50; i++) {
            small.revoke(refOf("other-" + i), CREATED, HALF_AN_HOUR, NOW + 2L * i);
            small.isRevoked("still-used", CREATED, NOW + 2L * i + 1);
        }

        assertThat(small.size()).isEqualTo(3);
        assertThat(small.isRevoked("still-used", CREATED, NOW + 200)).isTrue();
        assertThat(small.isRevoked("other-50", CREATED, NOW + 200)).isTrue();
        assertThat(small.isRevoked("other-1", CREATED, NOW + 200)).isFalse();
    }

    @Test
    public void countsASessionThatEndsAgainAsSeen() {
        RevokedSessions small = new RevokedSessions(2);
        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW + 1);
        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW + 2);

        small.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, NOW + 3);

        assertThat(small.size()).isEqualTo(2);
        assertThat(small.isRevoked("id-1", CREATED, NOW + 4)).isTrue();
        assertThat(small.isRevoked("id-2", CREATED, NOW + 4)).isFalse();
    }

    @Test
    public void aRequestWithAnotherSessionDoesNotChangeTheOrder() {
        RevokedSessions small = new RevokedSessions(2);
        small.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        small.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW + 1);
        // A new session that a store gave the same ID is not the session that ended.
        small.isRevoked("id-1", CREATED + 1, NOW + 2);

        small.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, NOW + 3);

        assertThat(small.isRevoked("id-1", CREATED, NOW + 4)).isFalse();
        assertThat(small.isRevoked("id-2", CREATED, NOW + 4)).isTrue();
    }

    @Test
    public void staysWithinItsLimitWhenSeveralThreadsUseIt() throws InterruptedException {
        int limit = 50;
        int threads = 4;
        int sessionsByThread = 2_000;
        RevokedSessions small = new RevokedSessions(limit);
        small.revoke(refOf("still-used"), CREATED, HALF_AN_HOUR, NOW);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> tasks = new ArrayList<>();

        for (int thread = 0; thread < threads; thread++) {
            String prefix = "thread-" + thread + "-";
            tasks.add(pool.submit(() -> {
                for (int i = 0; i < sessionsByThread; i++) {
                    small.revoke(refOf(prefix + i), CREATED, HALF_AN_HOUR, NOW + i);
                    small.isRevoked("still-used", CREATED, NOW + i);
                }
            }));
        }
        pool.shutdown();

        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(tasks).allSatisfy(task -> assertThatCode(task::get).doesNotThrowAnyException());
        assertThat(small.size()).isEqualTo(limit);
        assertThat(small.isRevoked("still-used", CREATED, NOW + sessionsByThread)).isTrue();
    }

    @Test
    public void removesTheExpiredReferencesOnceInEachInterval() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);
        revoked.revoke(refOf("id-2"), CREATED, HALF_AN_HOUR, NOW + 1);
        long firstExpiry = NOW + ONE_DAY_MS;

        // A removal is due: the first reference goes.
        revoked.revoke(refOf("id-3"), CREATED, HALF_AN_HOUR, firstExpiry);
        assertThat(revoked.size()).isEqualTo(2);

        // The second reference is now expired, but the next removal is not due yet.
        revoked.revoke(refOf("id-4"), CREATED, HALF_AN_HOUR, firstExpiry + 1);
        assertThat(revoked.size()).isEqualTo(3);
        assertThat(revoked.isRevoked("id-2", CREATED, firstExpiry + 1)).isFalse();

        revoked.revoke(refOf("id-5"), CREATED, HALF_AN_HOUR, firstExpiry + RevokedSessions.PURGE_INTERVAL_MS);
        assertThat(revoked.size()).isEqualTo(3);
    }

    @Test
    public void refusesASessionUntilTheEndOfTheRetentionTime() {
        revoked.revoke(refOf("id-1"), CREATED, HALF_AN_HOUR, NOW);

        assertThat(revoked.isRevoked("id-1", CREATED, NOW + ONE_DAY_MS - 1)).isTrue();
    }
}
