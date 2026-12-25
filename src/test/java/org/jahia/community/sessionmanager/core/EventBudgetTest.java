package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.core.EventBudget.Grant;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

public class EventBudgetTest {

    private static final long WINDOW_MS = 60_000L;
    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void givesACallerItsNumberOfEventsInAWindowAndMarksTheLastOne() {
        EventBudget budget = new EventBudget(2, 10, WINDOW_MS, 8);

        assertThat(budget.acquire("alice", NOW).grant()).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("alice", NOW + 1).grant()).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("alice", NOW + 2).grant()).isEqualTo(Grant.NONE);
        assertThat(budget.acquire("bob", NOW + 3).grant()).isEqualTo(Grant.GRANTED);
    }

    @Test
    public void givesAllTheCallersTogetherANumberOfEventsInAWindow() {
        EventBudget budget = new EventBudget(5, 3, WINDOW_MS, 8);

        assertThat(budget.acquire("a", NOW).grant()).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("b", NOW).grant()).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("c", NOW).grant()).isEqualTo(Grant.LAST_OF_ALL);
        assertThat(budget.acquire("d", NOW).grant()).isEqualTo(Grant.NONE);
    }

    @Test
    public void startsAgainInTheNextWindow() {
        EventBudget budget = new EventBudget(1, 10, WINDOW_MS, 8);
        assertThat(budget.acquire("alice", NOW).grant()).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("alice", NOW + WINDOW_MS - 1).grant()).isEqualTo(Grant.NONE);

        assertThat(budget.acquire("alice", NOW + WINDOW_MS).grant()).isEqualTo(Grant.LAST_OF_CALLER);
    }

    @Test
    public void startsAgainWhenTheClockGoesBack() {
        EventBudget budget = new EventBudget(1, 10, WINDOW_MS, 8);
        assertThat(budget.acquire("alice", NOW).grant()).isEqualTo(Grant.LAST_OF_CALLER);

        assertThat(budget.acquire("alice", NOW - 1).grant()).isEqualTo(Grant.LAST_OF_CALLER);
    }

    @Test
    public void countsTheCallersOverItsMaximumAsOneCaller() {
        EventBudget budget = new EventBudget(2, 100, WINDOW_MS, 2);
        budget.acquire("a", NOW);
        budget.acquire("b", NOW);

        assertThat(budget.acquire("c", NOW).grant()).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("d", NOW).grant()).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("e", NOW).grant()).isEqualTo(Grant.NONE);
        // A caller that the window already counts keeps its own number.
        assertThat(budget.acquire("a", NOW).grant()).isEqualTo(Grant.LAST_OF_CALLER);
    }

    @Test
    public void theFirstEventAfterAWindowGivesTheNumberOfRefusedEventsOnce() {
        EventBudget budget = new EventBudget(1, 10, WINDOW_MS, 8);
        budget.acquire("alice", NOW);
        assertThat(budget.acquire("alice", NOW + 1).refusedBefore()).isZero();
        budget.acquire("alice", NOW + 2);

        assertThat(budget.acquire("bob", NOW + WINDOW_MS).refusedBefore()).isEqualTo(2);
        assertThat(budget.acquire("carol", NOW + WINDOW_MS + 1).refusedBefore()).isZero();
    }

    @Test
    public void keepsTheNumberOfRefusedEventsUntilAnEventReportsIt() {
        EventBudget budget = new EventBudget(1, 1, WINDOW_MS, 8);
        budget.acquire("alice", NOW);
        budget.acquire("alice", NOW + 1);
        // The next window gives its one event to another caller, which reports the number.
        assertThat(budget.acquire("bob", NOW + WINDOW_MS).refusedBefore()).isEqualTo(1);
        budget.acquire("alice", NOW + WINDOW_MS + 1);
        budget.acquire("alice", NOW + WINDOW_MS + 2);

        assertThat(budget.acquire("alice", NOW + 2 * WINDOW_MS).refusedBefore()).isEqualTo(2);
    }

    @Test
    public void givesNoMoreThanItsNumberOfEventsToCallersOnSeveralThreads() throws Exception {
        int total = 50;
        EventBudget budget = new EventBudget(1_000, total, WINDOW_MS, 8);
        ExecutorService threads = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                Callable<Integer> task = () -> {
                    int granted = 0;
                    for (int i = 0; i < 200; i++) {
                        if (budget.acquire("caller", NOW).grant() != Grant.NONE) {
                            granted++;
                        }
                    }
                    return granted;
                };
                results.add(threads.submit(task));
            }
            int granted = 0;
            for (Future<Integer> result : results) {
                granted += result.get();
            }

            assertThat(granted).isEqualTo(total);
        } finally {
            threads.shutdownNow();
        }
    }
}
