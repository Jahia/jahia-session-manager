package org.jahia.community.sessionmanager.graphql;

import org.jahia.community.sessionmanager.SessionManagerService;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionManager.Action;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.community.sessionmanager.core.TerminationResult;
import org.jahia.community.sessionmanager.core.TerminationResult.Status;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SessionManagerMutationTest {

    private static final Actor ADMIN = Fixtures.DELEGATED_ACTOR;

    private final SessionManager manager = mock(SessionManager.class);
    private final SessionManagerMutation mutation = new SessionManagerMutation();

    @Test
    public void endsASessionByItsReference() {
        String ref = SessionRefs.refOf("id-1");
        when(manager.terminateSession(ref, ADMIN)).thenReturn(new TerminationResult(Status.TERMINATED, 1));

        GqlTerminationResult result = mutation.terminateSession(ref, ADMIN, manager);

        assertThat(result.getStatus()).isEqualTo("TERMINATED");
        verify(manager, never()).auditInvalidRequest(any(), any(), any());
    }

    @Test
    public void endsTheSessionsOfAUserByItsKey() {
        when(manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN))
                .thenReturn(new TerminationResult(Status.TERMINATED, 2));

        GqlTerminationResult result = mutation.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN, manager);

        assertThat(result.getCount()).isEqualTo(2);
        verify(manager, never()).auditInvalidRequest(any(), any(), any());
    }

    @Test
    public void postsAnEventAndRefusesAValueThatIsNotASessionReference() {
        assertThatThrownBy(() -> mutation.terminateSession("JSESSIONID-value", ADMIN, manager))
                .isInstanceOf(DataFetchingException.class);

        verify(manager).auditInvalidRequest(Action.END_SESSION, ADMIN,
                "the session reference is not valid: 16 characters");
        verify(manager, never()).terminateSession(any(), any());
    }

    @Test
    public void postsAnEventAndRefusesAValueThatIsNotAUserKey() {
        String tooLongKey = "/" + "a".repeat(2_000);

        assertThatThrownBy(() -> mutation.terminateUserSessions("alice", ADMIN, manager))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> mutation.terminateUserSessions(null, ADMIN, manager))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> mutation.terminateUserSessions(tooLongKey, ADMIN, manager))
                .isInstanceOf(DataFetchingException.class);

        verify(manager).auditInvalidRequest(Action.END_USER_SESSIONS, ADMIN, "the user key is not valid: 5 characters");
        verify(manager).auditInvalidRequest(Action.END_USER_SESSIONS, ADMIN, "the user key is not valid: no value");
        verify(manager).auditInvalidRequest(Action.END_USER_SESSIONS, ADMIN,
                "the user key is not valid: 2001 characters");
        verify(manager, never()).terminateUserSessions(any(), any());
    }

    @Test
    public void givesTheSessionManagerOfTheService() {
        SessionManagerService service = mock(SessionManagerService.class);
        when(service.getManager()).thenReturn(manager);

        assertThat(GraphQLSupport.managerFor(ADMIN, () -> service)).isSameAs(manager);
        assertThat(GraphQLSupport.manager(() -> service)).isSameAs(manager);
    }

    @Test
    public void refusesARequestWhenTheSessionManagerIsNotStarted() {
        SessionManagerService stopped = mock(SessionManagerService.class);

        assertThatThrownBy(() -> GraphQLSupport.managerFor(ADMIN, () -> null))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> GraphQLSupport.managerFor(ADMIN, () -> stopped))
                .isInstanceOf(DataFetchingException.class);
    }
}
