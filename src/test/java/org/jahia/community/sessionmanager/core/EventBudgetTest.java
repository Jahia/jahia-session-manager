package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.core.EventBudget.Grant;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class EventBudgetTest {

    private static final long WINDOW_MS = 60_000L;
    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void givesACallerItsNumberOfEventsInAWindowAndMarksTheLastOne() {
        EventBudget budget = new EventBudget(2, 10, WINDOW_MS, 8);

        assertThat(budget.acquire("alice", NOW)).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("alice", NOW + 1)).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("alice", NOW + 2)).isEqualTo(Grant.NONE);
        assertThat(budget.acquire("bob", NOW + 3)).isEqualTo(Grant.GRANTED);
    }

    @Test
    public void givesAllTheCallersTogetherANumberOfEventsInAWindow() {
        EventBudget budget = new EventBudget(5, 3, WINDOW_MS, 8);

        assertThat(budget.acquire("a", NOW)).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("b", NOW)).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("c", NOW)).isEqualTo(Grant.LAST_OF_ALL);
        assertThat(budget.acquire("d", NOW)).isEqualTo(Grant.NONE);
    }

    @Test
    public void startsAgainInTheNextWindow() {
        EventBudget budget = new EventBudget(1, 10, WINDOW_MS, 8);
        assertThat(budget.acquire("alice", NOW)).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("alice", NOW + WINDOW_MS - 1)).isEqualTo(Grant.NONE);

        assertThat(budget.acquire("alice", NOW + WINDOW_MS)).isEqualTo(Grant.LAST_OF_CALLER);
    }

    @Test
    public void startsAgainWhenTheClockGoesBack() {
        EventBudget budget = new EventBudget(1, 10, WINDOW_MS, 8);
        assertThat(budget.acquire("alice", NOW)).isEqualTo(Grant.LAST_OF_CALLER);

        assertThat(budget.acquire("alice", NOW - 1)).isEqualTo(Grant.LAST_OF_CALLER);
    }

    @Test
    public void countsTheCallersOverItsMaximumAsOneCaller() {
        EventBudget budget = new EventBudget(2, 100, WINDOW_MS, 2);
        budget.acquire("a", NOW);
        budget.acquire("b", NOW);

        assertThat(budget.acquire("c", NOW)).isEqualTo(Grant.GRANTED);
        assertThat(budget.acquire("d", NOW)).isEqualTo(Grant.LAST_OF_CALLER);
        assertThat(budget.acquire("e", NOW)).isEqualTo(Grant.NONE);
        // A caller that the window already counts keeps its own number.
        assertThat(budget.acquire("a", NOW)).isEqualTo(Grant.LAST_OF_CALLER);
    }
}
