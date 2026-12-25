package org.jahia.community.sessionmanager;

import org.jahia.api.Constants;
import org.jahia.community.sessionmanager.core.ClientInfo;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.UserIdentity;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import javax.servlet.http.HttpSessionEvent;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SessionTrackingFilterTest {

    private final SessionManager manager = mock(SessionManager.class);
    private final SessionManagerService service = mock(SessionManagerService.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final HttpSession session = mock(HttpSession.class);
    private final SessionTrackingFilter filter = new SessionTrackingFilter();

    @Before
    public void setUp() {
        when(service.getManager()).thenReturn(manager);
        filter.setService(service);
        filter.init((javax.servlet.FilterConfig) null);
        when(request.getSession(false)).thenReturn(session);
        when(request.getRemoteAddr()).thenReturn("192.0.2.10");
        when(request.getHeader("User-Agent")).thenReturn("agent");
    }

    private static JahiaUser user(String name, String path) {
        JahiaUser user = mock(JahiaUser.class);
        when(user.getName()).thenReturn(name);
        when(user.getUsername()).thenReturn(name);
        when(user.getLocalPath()).thenReturn(path);
        return user;
    }

    @Test
    public void recordsTheRequestOfASignedInUserAfterTheRequest() throws IOException, ServletException {
        JahiaUser alice = user("alice", "/users/ab/cd/alice");
        when(session.getAttribute(Constants.SESSION_USER)).thenReturn(alice);

        filter.doFilter(request, response, chain);

        ArgumentCaptor<UserIdentity> identity = ArgumentCaptor.forClass(UserIdentity.class);
        ArgumentCaptor<ClientInfo> client = ArgumentCaptor.forClass(ClientInfo.class);
        InOrder order = inOrder(chain, manager);
        order.verify(chain).doFilter(request, response);
        order.verify(manager).recordRequest(eq(session), identity.capture(), client.capture());
        assertThat(identity.getValue().userKey()).isEqualTo("/users/ab/cd/alice");
        assertThat(identity.getValue().username()).isEqualTo("alice");
        assertThat(client.getValue().sourceIp()).isEqualTo("192.0.2.10");
    }

    @Test
    public void invalidatesASessionThatAnAdministratorEndedBeforeTheRequestRuns() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(session.getCreationTime()).thenReturn(1_000L);
        when(manager.isRevoked("id-1", 1_000L)).thenReturn(true);

        filter.doFilter(request, response, chain);

        InOrder order = inOrder(session, chain);
        order.verify(session).invalidate();
        order.verify(chain).doFilter(request, response);
        verify(response, never()).sendError(anyInt());
    }

    @Test
    public void leavesOtherSessionsAlone() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");

        filter.doFilter(request, response, chain);

        verify(session, never()).invalidate();
    }

    @Test
    public void aFailureOfTheRevocationCheckNeverBreaksTheRequest() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenThrow(new RuntimeException("boom"));

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response, never()).sendError(anyInt());
        verify(session, never()).invalidate();
    }

    @Test
    public void refusesTheRequestWhenAnEndedSessionCannotBeInvalidated() throws IOException, ServletException {
        JahiaUser alice = user("alice", "/users/ab/cd/alice");
        when(session.getAttribute(Constants.SESSION_USER)).thenReturn(alice);
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new RuntimeException("id-1 cannot be removed")).when(session).invalidate();

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(response).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        verify(manager, never()).recordRequest(any(), any(), any());
    }

    @Test
    public void refusesTheRequestWhenAnEndedSessionIsStillThereAfterAnIllegalState()
            throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new IllegalStateException("not now")).when(session).invalidate();

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(response).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    }

    @Test
    public void runsTheRequestWhenTheEndedSessionHadAlreadyEnded() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new IllegalStateException("already invalidated")).when(session).invalidate();
        // The first call gives the session to check. The second call confirms that it is gone.
        when(request.getSession(false)).thenReturn(session, (HttpSession) null);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response, never()).sendError(anyInt());
    }

    @Test
    public void refusesTheRequestWhenItCannotConfirmThatTheEndedSessionIsGone() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new IllegalStateException("not now")).when(session).invalidate();
        when(request.getSession(false)).thenReturn(session).thenThrow(new RuntimeException("store down"));

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(response).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    }

    @Test
    public void sendsNoErrorOnACommittedResponseAndStillRefusesTheRequest() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new RuntimeException("boom")).when(session).invalidate();
        // A servlet container refuses an error on a response that is already committed.
        when(response.isCommitted()).thenReturn(true);
        doThrow(new IllegalStateException("committed")).when(response).sendError(anyInt());

        assertThatCode(() -> filter.doFilter(request, response, chain)).doesNotThrowAnyException();

        verify(chain, never()).doFilter(any(), any());
        verify(response, never()).sendError(anyInt());
        verify(manager, never()).recordRequest(any(), any(), any());
    }

    @Test
    public void refusesARequestWithAnEndedSessionEvenWithoutAnHttpResponse() throws IOException, ServletException {
        ServletResponse plain = mock(ServletResponse.class);
        when(session.getId()).thenReturn("id-1");
        when(manager.isRevoked("id-1", 0L)).thenReturn(true);
        doThrow(new RuntimeException("boom")).when(session).invalidate();

        filter.doFilter(request, plain, chain);

        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    public void aSessionThatEndsDuringTheRevocationCheckIsNotAnError() throws IOException, ServletException {
        when(session.getId()).thenReturn("id-1");
        when(session.getCreationTime()).thenThrow(new IllegalStateException("invalidated"));

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response, never()).sendError(anyInt());
    }

    @Test
    public void neverCreatesASession() throws IOException, ServletException {
        when(request.getSession(false)).thenReturn(null);

        filter.doFilter(request, response, chain);

        verify(request, never()).getSession();
        verify(request, never()).getSession(true);
        verify(manager, never()).recordRequest(any(), any(), any());
    }

    @Test
    public void ignoresTheGuestAndASessionWithoutUser() throws IOException, ServletException {
        JahiaUser guest = user("guest", "/users/guest");
        when(session.getAttribute(Constants.SESSION_USER)).thenReturn(guest, (Object) null);

        filter.doFilter(request, response, chain);
        filter.doFilter(request, response, chain);

        verify(manager, never()).recordRequest(any(), any(), any());
    }

    @Test
    public void aSessionThatEndedDuringTheRequestIsNotAnError() {
        when(session.getAttribute(Constants.SESSION_USER)).thenThrow(new IllegalStateException("invalidated"));

        assertThatCode(() -> filter.doFilter(request, response, chain)).doesNotThrowAnyException();
    }

    @Test
    public void aFailureOfTheModuleNeverBreaksTheRequest() {
        JahiaUser alice = user("alice", "/users/ab/cd/alice");
        when(session.getAttribute(Constants.SESSION_USER)).thenReturn(alice);
        doThrow(new RuntimeException("boom")).when(manager).recordRequest(any(), any(), any());

        assertThatCode(() -> filter.doFilter(request, response, chain)).doesNotThrowAnyException();
    }

    @Test
    public void letsAnErrorOfTheRequestPassAndStillRecordsIt() throws IOException, ServletException {
        JahiaUser alice = user("alice", "/users/ab/cd/alice");
        when(session.getAttribute(Constants.SESSION_USER)).thenReturn(alice);
        doThrow(new ServletException("page failed")).when(chain).doFilter(request, response);

        assertThatThrownBy(() -> filter.doFilter(request, response, chain)).isInstanceOf(ServletException.class);
        verify(manager).recordRequest(any(), any(), any());
    }

    @Test
    public void ignoresARequestThatIsNotHttp() throws IOException, ServletException {
        ServletRequest other = mock(ServletRequest.class);

        filter.doFilter(other, response, chain);

        verify(chain).doFilter(other, response);
        verify(request, never()).getSession(anyBoolean());
    }

    @Test
    public void runsAfterTheSessionFiltersAndBeforeEveryFilterThatReadsTheUserOnEveryUrl() {
        // distributed-sessions wraps the session at -5.5. The Jahia core has filters at -4, checks the
        // access to the URLs of the platform at -3, and signs the user in at -1.
        assertThat(filter.getOrder()).isGreaterThan(-4f).isLessThan(-3f);
        assertThat(filter.isMatchAllUrls()).isTrue();
        assertThatCode(filter::destroy).doesNotThrowAnyException();
    }

    @Test
    public void theListenerRemovesASessionThatEnds() {
        SessionEndListener listener = new SessionEndListener();
        listener.setService(service);
        when(session.getId()).thenReturn("id-1");

        listener.sessionDestroyed(new HttpSessionEvent(session));
        listener.sessionDestroyed(null);

        verify(manager).sessionEnded("id-1");
    }
}
