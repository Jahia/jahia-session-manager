package org.jahia.community.sessionmanager.graphql;

import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.community.sessionmanager.core.TerminationResult;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.junit.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GraphQLTypesTest {

    @Test
    public void aSessionShowsItsRefAndIsoTimesAndNoSessionId() {
        GqlSession session = new GqlSession(Fixtures.newRecord("id-1", Fixtures.ALICE, "node-a", 5_000L), true);

        assertThat(session.getRef()).isEqualTo(SessionRefs.refOf("id-1"));
        assertThat(session.getUserKey()).isEqualTo(Fixtures.ALICE_KEY);
        assertThat(session.getUsername()).isEqualTo("alice");
        assertThat(session.getCreationTime()).isEqualTo("1970-01-01T00:00:01Z");
        assertThat(session.getLastAccessTime()).isEqualTo("1970-01-01T00:00:05Z");
        assertThat(session.getMaxInactiveSeconds()).isEqualTo(1800);
        assertThat(session.getSourceIp()).isEqualTo("192.0.2.10");
        assertThat(session.getUserAgent()).isEqualTo("agent");
        assertThat(session.getNode()).isEqualTo("node-a");
        assertThat(session.isCurrent()).isTrue();
        for (Method method : GqlSession.class.getDeclaredMethods()) {
            assertThat(method.getName().toLowerCase()).doesNotContain("sessionid");
        }
    }

    @Test
    public void theStatusAndTheResultShowTheirValues() {
        GqlStatus status = new GqlStatus("node-a", true, false);
        GqlTerminationResult result = new GqlTerminationResult(
                new TerminationResult(TerminationResult.Status.REQUESTED, 1));

        assertThat(status.getNode()).isEqualTo("node-a");
        assertThat(status.isClusterWide()).isTrue();
        assertThat(status.isDistributedSessions()).isFalse();
        assertThat(result.getStatus()).isEqualTo("REQUESTED");
        assertThat(result.getCount()).isEqualTo(1);
    }

    @Test
    public void everyFieldRequiresThePermissionOfTheModule() {
        for (Class<?> type : new Class<?>[]{SessionManagerQuery.class, SessionManagerMutation.class}) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(graphql.annotations.annotationTypes.GraphQLField.class)) {
                    org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission permission = method
                            .getAnnotation(org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission.class);
                    assertThat(permission).as(type.getSimpleName() + "." + method.getName()).isNotNull();
                    assertThat(permission.value()).isEqualTo("sessionManagerAdmin");
                }
            }
        }
    }

    @Test
    public void theMutationRefusesInvalidArgumentsBeforeItReachesTheService() {
        SessionManagerMutation mutation = new SessionManagerMutation();
        String tooLongKey = "/" + "a".repeat(2_000);

        assertThatThrownBy(() -> mutation.terminateSession("JSESSIONID-value", null))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> mutation.terminateUserSessions("alice", null))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> mutation.terminateUserSessions(null, null))
                .isInstanceOf(DataFetchingException.class);
        assertThatThrownBy(() -> mutation.terminateUserSessions(tooLongKey, null))
                .isInstanceOf(DataFetchingException.class);
    }

    @Test
    public void theCurrentRefIsTheHashOfTheSessionOfTheRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn("id-1");
        when(request.getSession(false)).thenReturn(session);

        assertThat(GraphQLSupport.currentRef(request)).isEqualTo(SessionRefs.refOf("id-1"));
        assertThat(GraphQLSupport.currentRef(null)).isNull();
        assertThat(GraphQLSupport.currentRef(mock(HttpServletRequest.class))).isNull();
    }
}
