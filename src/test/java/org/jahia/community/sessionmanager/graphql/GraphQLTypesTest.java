package org.jahia.community.sessionmanager.graphql;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.community.sessionmanager.core.TerminationResult;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.services.usermanager.JahiaUser;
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
        GqlStatus status = new GqlStatus("node-a", true, false, true);
        GqlTerminationResult result = new GqlTerminationResult(
                new TerminationResult(TerminationResult.Status.REQUESTED, 1));

        assertThat(status.getNode()).isEqualTo("node-a");
        assertThat(status.isClusterWide()).isTrue();
        assertThat(status.isDistributedSessions()).isFalse();
        assertThat(status.isTruncated()).isTrue();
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

    private static JahiaUser user(String name, String path, boolean isRoot) {
        JahiaUser user = mock(JahiaUser.class);
        when(user.getName()).thenReturn(name);
        when(user.getLocalPath()).thenReturn(path);
        when(user.isRoot()).thenReturn(isRoot);
        return user;
    }

    private static HttpServletRequest requestFrom(String address, Object realUser) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn(address);
        when(request.getAttribute(GraphQLSupport.SUDO_REAL_USER)).thenReturn(realUser);
        return request;
    }

    @Test
    public void theActorIsTheUserOfTheRequestWithItsPath() {
        JahiaUser alice = user("alice", Fixtures.ALICE_KEY, false);

        Actor actor = GraphQLSupport.actor(alice, requestFrom("203.0.113.5", null));

        assertThat(actor).isEqualTo(new Actor("alice", Fixtures.ALICE_KEY, null, "203.0.113.5", false));
    }

    @Test
    public void theActorIsRootOnlyWhenTheRequestRunsAsRootWithNoElevation() {
        JahiaUser root = user("root", Fixtures.ROOT_KEY, true);
        JahiaUser jdoe = user("jdoe", "/users/jd/oe/jdoe", false);

        Actor plain = GraphQLSupport.actor(root, requestFrom("203.0.113.5", null));
        Actor elevated = GraphQLSupport.actor(root, requestFrom("203.0.113.5", jdoe));

        assertThat(plain).isEqualTo(new Actor("root", Fixtures.ROOT_KEY, null, "203.0.113.5", true));
        assertThat(elevated).isEqualTo(new Actor("jdoe", "/users/jd/oe/jdoe", "root", "203.0.113.5", false));
    }

    @Test
    public void theActorOfAnElevationIsNotRootWhenTheRealUserHasTheNameOfTheRunningUser() {
        JahiaUser root = user("root", Fixtures.ROOT_KEY, true);

        // The attribute holds a name only: another account can have the name of the running user.
        Actor actor = GraphQLSupport.actor(root, requestFrom("203.0.113.5", "root"));

        assertThat(actor).isEqualTo(new Actor("root", null, "root", "203.0.113.5", false));
    }

    @Test
    public void theActorOfAnElevationIsNotRootWhenTheRealUserIsAUserObjectWithTheSameName() {
        JahiaUser root = user("root", Fixtures.ROOT_KEY, true);
        JahiaUser siteUser = user("root", "/sites/acme/users/root", false);

        Actor sameName = GraphQLSupport.actor(root, requestFrom("203.0.113.5", siteUser));
        Actor sameObject = GraphQLSupport.actor(root, requestFrom("203.0.113.5", root));

        assertThat(sameName).isEqualTo(new Actor("root", "/sites/acme/users/root", "root", "203.0.113.5", false));
        assertThat(sameObject).isEqualTo(new Actor("root", Fixtures.ROOT_KEY, "root", "203.0.113.5", false));
    }

    @Test
    public void theActorOfAnElevationIsNotRootWhenTheRealUserHasAnUnexpectedType() {
        JahiaUser root = user("root", Fixtures.ROOT_KEY, true);

        Actor unexpectedType = GraphQLSupport.actor(root, requestFrom("203.0.113.5", new StringBuilder("jdoe")));
        Actor emptyName = GraphQLSupport.actor(root, requestFrom("203.0.113.5", ""));

        // The real user is not known: the event names the running account, and marks the elevation.
        Actor runningAccount = new Actor("root", Fixtures.ROOT_KEY, "root", "203.0.113.5", false);
        assertThat(unexpectedType).isEqualTo(runningAccount);
        assertThat(emptyName).isEqualTo(runningAccount);
    }

    @Test
    public void theActorOfAnElevationHasNoPathWhenOnlyItsNameIsKnown() {
        JahiaUser root = user("root", Fixtures.ROOT_KEY, true);

        Actor actor = GraphQLSupport.actor(root, requestFrom("203.0.113.5", "jdoe"));

        assertThat(actor).isEqualTo(new Actor("jdoe", null, "root", "203.0.113.5", false));
    }

    @Test
    public void theActorHasNoNameWithoutAUserAndWithoutARequest() {
        Actor actor = GraphQLSupport.actor(null, null);

        assertThat(actor).isEqualTo(new Actor("", null, null, "", false));
    }
}
