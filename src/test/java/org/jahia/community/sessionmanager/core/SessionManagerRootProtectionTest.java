package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.core.TerminationResult.Status;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.servlet.http.HttpSession;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Only {@code root} can end a session of {@code root}, or all the sessions of {@code root}. */
public class SessionManagerRootProtectionTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long CREATED = NOW - 5_000L;

    private final LocalSessionRegistry registry = new LocalSessionRegistry("node-a");
    private final SessionEnder ender = mock(SessionEnder.class);
    private final UserSessionInvalidator invalidator = mock(UserSessionInvalidator.class);
    private final AuditPublisher audit = mock(AuditPublisher.class);
    private final FakeCluster cluster = new FakeCluster();
    private final HttpSession rootSession = Fixtures.session("id-root", CREATED, 1800);
    private final String rootRef = SessionRefs.refOf("id-root");
    private SessionManager manager;

    @Before
    public void setUp() {
        manager = new SessionManager(registry, ender, () -> cluster, invalidator, audit, () -> NOW, "node-a");
        when(ender.end(any())).thenReturn(true);
        when(invalidator.lookup(Fixtures.ROOT_KEY)).thenReturn(Fixtures.ROOT);
        when(invalidator.lookup(Fixtures.ALICE_KEY)).thenReturn(Fixtures.ALICE);
        when(invalidator.isRootUser(Fixtures.ROOT_KEY)).thenReturn(true);
        when(invalidator.invalidateSessionsBefore(any(), anyLong())).thenReturn(true);
    }

    private Map<String, String> postedEvent(String type) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> event = ArgumentCaptor.forClass(Map.class);
        verify(audit).post(eq(type), event.capture());
        return event.getValue();
    }

    private void expectNothingEnded() {
        expectNothingEnded("id-root");
    }

    /** Nothing is removed, refused, marked or sent to the cluster. */
    private void expectNothingEnded(String sessionId) {
        verify(ender, never()).end(any());
        verify(invalidator, never()).invalidateSessionsBefore(any(), anyLong());
        assertThat(cluster.messages).isEmpty();
        assertThat(manager.isRevoked(sessionId, CREATED)).isFalse();
    }

    @Test
    public void refusesASessionOfRootToAnAdministratorWhoIsNotRoot() {
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        TerminationResult result = manager.terminateSession(rootRef, Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        assertThat(result.count()).isZero();
        assertThat(registry.size()).isEqualTo(1);
        expectNothingEnded();
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("actor", "jdoe")
                .containsEntry("actorPath", "/users/jd/oe/jdoe").containsEntry("target", "root")
                .containsEntry("path", Fixtures.ROOT_KEY).containsEntry("sessionRef", rootRef)
                .containsEntry("detail", "only root can end a session of root");
    }

    @Test
    public void refusesASessionOfRootOnAnotherNodeToAnAdministratorWhoIsNotRoot() {
        cluster.publish(Fixtures.newRecord("id-root", Fixtures.ROOT, "node-b", NOW));

        TerminationResult result = manager.terminateSession(rootRef, Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        assertThat(cluster.messages).isEmpty();
        assertThat(manager.isRevoked("id-root", Fixtures.RECORD_CREATED)).isFalse();
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure");
    }

    @Test
    public void refusesAllTheSessionsOfRootToAnAdministratorWhoIsNotRoot() {
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ROOT_KEY, Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FORBIDDEN);
        assertThat(result.count()).isZero();
        assertThat(registry.size()).isEqualTo(1);
        expectNothingEnded();
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("actor", "jdoe")
                .containsEntry("target", "root").containsEntry("path", Fixtures.ROOT_KEY)
                .containsEntry("detail", "only root can end a session of root");
    }

    @Test
    public void refusesAnAdministratorWhoRunsAsRootThroughAnElevation() {
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);
        Actor elevated = new Actor("jdoe", "/users/jd/oe/jdoe", "root", "203.0.113.9", false);

        assertThat(manager.terminateSession(rootRef, elevated).status()).isEqualTo(Status.FORBIDDEN);
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    public void letsRootEndASessionOfRoot() {
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        TerminationResult result = manager.terminateSession(rootRef, Fixtures.ROOT_ACTOR);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "success");
    }

    @Test
    public void letsRootEndAllTheSessionsOfRoot() {
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ROOT_KEY, Fixtures.ROOT_ACTOR);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        verify(invalidator).invalidateSessionsBefore(Fixtures.ROOT_KEY, NOW);
    }

    @Test
    public void letsAnAdministratorWhoIsNotRootEndTheSessionsOfAnotherUser() {
        manager.recordRequest(Fixtures.session("id-1", CREATED, 1800), Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult one = manager.terminateSession(SessionRefs.refOf("id-1"), Fixtures.DELEGATED_ACTOR);
        TerminationResult all = manager.terminateUserSessions(Fixtures.ALICE_KEY, Fixtures.DELEGATED_ACTOR);

        assertThat(one.status()).isEqualTo(Status.TERMINATED);
        assertThat(all.status()).isEqualTo(Status.TERMINATED);
    }

    // A fault of the repository is not a refusal for root: the status must not name root as the cause.
    @Test
    public void reportsAFailureForASessionWhenItCannotCheckWhetherTheUserIsRoot() {
        when(invalidator.isRootUser(Fixtures.ALICE_KEY)).thenThrow(new IllegalStateException("repository down"));
        manager.recordRequest(Fixtures.session("id-1", CREATED, 1800), Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult result = manager.terminateSession(SessionRefs.refOf("id-1"), Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(result.count()).isZero();
        assertThat(registry.size()).isEqualTo(1);
        expectNothingEnded("id-1");
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("actor", "jdoe")
                .containsEntry("target", "alice").containsEntry("path", Fixtures.ALICE_KEY)
                .containsEntry("sessionRef", SessionRefs.refOf("id-1"))
                .containsEntry("detail", "the module could not check whether the user is root");
    }

    @Test
    public void reportsAFailureForASessionOfAnotherNodeWhenItCannotCheckWhetherTheUserIsRoot() {
        when(invalidator.isRootUser(Fixtures.ALICE_KEY)).thenThrow(new IllegalStateException("repository down"));
        cluster.publish(Fixtures.newRecord("id-1", Fixtures.ALICE, "node-b", NOW));

        TerminationResult result = manager.terminateSession(SessionRefs.refOf("id-1"), Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(result.count()).isZero();
        assertThat(cluster.messages).isEmpty();
        assertThat(manager.isRevoked("id-1", Fixtures.RECORD_CREATED)).isFalse();
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure")
                .containsEntry("detail", "the module could not check whether the user is root");
    }

    @Test
    public void reportsAFailureForAllTheSessionsOfAUserWhenItCannotCheckWhetherTheUserIsRoot() {
        when(invalidator.isRootUser(Fixtures.ALICE_KEY)).thenThrow(new IllegalStateException("repository down"));
        manager.recordRequest(Fixtures.session("id-1", CREATED, 1800), Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, Fixtures.DELEGATED_ACTOR);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(result.count()).isZero();
        assertThat(registry.size()).isEqualTo(1);
        expectNothingEnded("id-1");
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("actor", "jdoe")
                .containsEntry("target", "alice").containsEntry("path", Fixtures.ALICE_KEY)
                .containsEntry("count", "0")
                .containsEntry("detail", "the module could not check whether the user is root");
    }

    // The module cannot tell that the user is root, so it does not say so, even when the user is root.
    @Test
    public void reportsAFailureAndNotARefusalForRootWhenItCannotCheckTheRootUser() {
        when(invalidator.isRootUser(Fixtures.ROOT_KEY)).thenThrow(new IllegalStateException("repository down"));
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        TerminationResult one = manager.terminateSession(rootRef, Fixtures.DELEGATED_ACTOR);
        TerminationResult all = manager.terminateUserSessions(Fixtures.ROOT_KEY, Fixtures.DELEGATED_ACTOR);

        assertThat(one).isEqualTo(new TerminationResult(Status.FAILED, 0));
        assertThat(all).isEqualTo(new TerminationResult(Status.FAILED, 0));
        assertThat(registry.size()).isEqualTo(1);
        expectNothingEnded();
    }

    @Test
    public void doesNotAskWhetherTheUserIsRootWhenTheAdministratorIsRoot() {
        when(invalidator.isRootUser(any())).thenThrow(new IllegalStateException("repository down"));
        manager.recordRequest(rootSession, Fixtures.ROOT, Fixtures.CLIENT);

        assertThat(manager.terminateSession(rootRef, Fixtures.ROOT_ACTOR).status()).isEqualTo(Status.TERMINATED);
    }
}
