package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SystemWorkTest {

    private static final String ADMINISTRATOR = "jdoe";

    /** The current user of the thread, as the JCR session factory of Jahia holds it. */
    private final AtomicReference<String> threadUser = new AtomicReference<>(ADMINISTRATOR);
    private final SystemWork<String> systemWork = new SystemWork<>(threadUser::get, threadUser::set);

    @Test
    public void runsTheTaskWithoutACurrentUser() {
        List<Optional<String>> seen = new ArrayList<>();

        systemWork.call(() -> seen.add(Optional.ofNullable(threadUser.get())));

        assertThat(seen).containsExactly(Optional.empty());
    }

    @Test
    public void givesTheUserBackToTheThreadAfterTheTask() {
        systemWork.call(() -> "done");

        assertThat(threadUser.get()).isEqualTo(ADMINISTRATOR);
    }

    @Test
    public void returnsTheResultOfTheTask() {
        assertThat(systemWork.call(() -> "done")).isEqualTo("done");
    }

    @Test
    public void givesTheUserBackToTheThreadWhenTheTaskFails() {
        IllegalStateException fault = new IllegalStateException("the repository is down");

        assertThatThrownBy(() -> systemWork.call(() -> {
            throw fault;
        })).isSameAs(fault);

        assertThat(threadUser.get()).isEqualTo(ADMINISTRATOR);
    }

    @Test
    public void leavesAThreadWithoutAUserAsItWas() {
        threadUser.set(null);

        systemWork.call(() -> "done");

        assertThat(threadUser.get()).isNull();
    }

    @Test
    public void givesTheUserBackOnlyOnceTheTaskIsOver() {
        List<String> order = new ArrayList<>();
        SystemWork<String> recorded = new SystemWork<>(threadUser::get, user -> {
            order.add("user=" + user);
            threadUser.set(user);
        });

        recorded.call(() -> order.add("task"));

        assertThat(order).containsExactly("user=null", "task", "user=" + ADMINISTRATOR);
    }
}
