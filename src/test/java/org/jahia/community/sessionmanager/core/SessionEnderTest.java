package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.core.LocalSessionRegistry.Tracked;
import org.junit.Test;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class SessionEnderTest {

    private final HttpSession session = Fixtures.session("id-1", 1_000L, 1800);
    private final Tracked tracked = new LocalSessionRegistry("node-a").track(session, Fixtures.ALICE, Fixtures.CLIENT,
            2_000L, true);
    /** A session of a shared store: the registry holds no session object. */
    private final Tracked shared = new LocalSessionRegistry("node-a").track(session, Fixtures.ALICE, Fixtures.CLIENT,
            2_000L, false);

    /** Has the method of the service of distributed-sessions that the module calls. */
    public static class FakeDistributedSessions {
        final List<String> removed = new ArrayList<>();

        public void removeSession(String id) {
            removed.add(id);
        }
    }

    /** A service whose removal fails. */
    public static class FailingDistributedSessions {
        public void removeSession(String id) {
            throw new IllegalStateException("store down for " + id);
        }
    }

    @Test
    public void invalidatesTheSessionOnAPlainServer() {
        SessionEnder ender = new SessionEnder(() -> null);

        assertThat(ender.end(tracked)).isTrue();
        assertThat(ender.isDistributed()).isFalse();
        verify(session).invalidate();
    }

    @Test
    public void aSessionThatAlreadyEndedCountsAsEnded() {
        doThrow(new IllegalStateException("already invalidated")).when(session).invalidate();

        assertThat(new SessionEnder(() -> null).end(tracked)).isTrue();
    }

    @Test
    public void removesTheSessionFromTheSharedStoreWithDistributedSessions() {
        FakeDistributedSessions service = new FakeDistributedSessions();
        SessionEnder ender = new SessionEnder(() -> service);

        assertThat(ender.end(shared)).isTrue();
        assertThat(ender.isDistributed()).isTrue();
        assertThat(service.removed).containsExactly("id-1");
        // The session object is a wrapper of one request: the module must not use it.
        verify(session, never()).invalidate();
    }

    @Test
    public void reportsAFailureOfTheSharedStore() {
        assertThat(new SessionEnder(FailingDistributedSessions::new).end(shared)).isFalse();
    }

    @Test
    public void reportsAServiceWithoutTheExpectedMethod() {
        assertThat(new SessionEnder(Object::new).end(shared)).isFalse();
    }

    @Test
    public void reportsASharedSessionWhenDistributedSessionsStopped() {
        assertThat(new SessionEnder(() -> null).end(shared)).isFalse();
    }

    @Test
    public void endsASessionBothWaysWhenDistributedSessionsStartedLater() {
        FakeDistributedSessions service = new FakeDistributedSessions();

        assertThat(new SessionEnder(() -> service).end(tracked)).isTrue();
        verify(session).invalidate();
        assertThat(service.removed).containsExactly("id-1");
    }

    @Test
    public void reportsASessionObjectThatCannotBeInvalidated() {
        org.mockito.Mockito.doThrow(new RuntimeException("id-1 leaked")).when(session).invalidate();

        assertThat(new SessionEnder(() -> null).end(tracked)).isFalse();
    }
}
