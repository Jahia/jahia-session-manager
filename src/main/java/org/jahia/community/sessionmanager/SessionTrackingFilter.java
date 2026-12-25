package org.jahia.community.sessionmanager;

import org.jahia.api.Constants;
import org.jahia.bin.filters.AbstractServletFilter;
import org.jahia.community.sessionmanager.core.ClientInfo;
import org.jahia.community.sessionmanager.core.UserIdentity;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;

/**
 * Records each request of a signed-in user. A session listener cannot do this: it gets no
 * request, so it knows neither the address nor the user agent of the client.
 * <p>
 * The filter reads the session after the request, because a login creates the session during the
 * request. Before the request, it invalidates a session that an administrator ended. It never
 * creates a session.
 * <p>
 * A fault of the module never stops a request, with one exception. When an administrator ended the
 * session of the request and the filter cannot invalidate it, the filter answers with the HTTP
 * status 503, and the request does not run: it would run as the user of the ended session. The
 * filter answers this way until the session is gone, or until the node no longer keeps its
 * reference.
 */
@Component(service = AbstractServletFilter.class, immediate = true)
public class SessionTrackingFilter extends AbstractServletFilter {

    /**
     * After the session filters of distributed-sessions (-5.6 and -5.5), so that the filter sees
     * the shared session. Before every filter of the Jahia core that reads the user of the session:
     * the filter that checks the access to the URLs of the platform (-3) and the filter that signs
     * the user in (-1). A request with an ended session therefore runs as the guest user on every URL.
     */
    static final float ORDER = -3.5f;

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionTrackingFilter.class);

    private SessionManagerService service;

    public SessionTrackingFilter() {
        setFilterName("SessionManagerTrackingFilter");
        setMatchAllUrls(true);
        setOrder(ORDER);
    }

    @Reference
    public void setService(SessionManagerService service) {
        this.service = service;
    }

    @Override
    public void init(FilterConfig filterConfig) {
        // Nothing to prepare.
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (request instanceof HttpServletRequest httpRequest && keepsRevokedSession(httpRequest)) {
            // The session is ended, and it is still there: the request must not run with it.
            refuse(response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (request instanceof HttpServletRequest httpRequest) {
                recordRequest(httpRequest);
            }
        }
    }

    @Override
    public void destroy() {
        // Nothing to release.
    }

    /** Answers with the HTTP status 503. The caller stops the request in every case. */
    private static void refuse(ServletResponse response) throws IOException {
        if (!(response instanceof HttpServletResponse httpResponse)) {
            return;
        }
        if (httpResponse.isCommitted()) {
            // The container refuses an error on a committed response: the request stops with no new status.
            LOGGER.warn("Cannot answer with the status 503, the response is already committed: the request stops");
            return;
        }
        httpResponse.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    }

    /**
     * Invalidates the session of the request when an administrator ended it.
     *
     * @return {@code true} when the session is ended and the filter could not invalidate it. A
     *         check that fails gives {@code false}: the filter then does not know that the session
     *         is ended, and a fault of the module must not stop every request.
     */
    private boolean keepsRevokedSession(HttpServletRequest request) {
        HttpSession session;
        try {
            session = request.getSession(false);
            if (session == null || !service.getManager().isRevoked(session.getId(), session.getCreationTime())) {
                return false;
            }
        } catch (IllegalStateException e) {
            LOGGER.debug("The session had already ended");
            return false;
        } catch (RuntimeException | LinkageError e) {
            // The message can carry the session ID: log the class only.
            LOGGER.warn("Cannot check whether the session was ended: {}", e.getClass().getName());
            return false;
        }
        return !invalidate(request, session);
    }

    /**
     * @return {@code true} when the request has no session after the call
     */
    private static boolean invalidate(HttpServletRequest request, HttpSession session) {
        try {
            session.invalidate();
            return true;
        } catch (IllegalStateException e) {
            // The session can have ended a moment ago. The exception alone does not prove it.
            return hasNoSession(request);
        } catch (RuntimeException | LinkageError e) {
            // The message can carry the session ID: log the class only.
            LOGGER.error("Cannot invalidate a session that an administrator ended, the request is refused: {}",
                    e.getClass().getName());
            return false;
        }
    }

    private static boolean hasNoSession(HttpServletRequest request) {
        try {
            if (request.getSession(false) == null) {
                LOGGER.debug("The session had already ended");
                return true;
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("Cannot read the session of the request again: {}", e.getClass().getName());
        }
        LOGGER.error("A session that an administrator ended is still there, the request is refused");
        return false;
    }

    private void recordRequest(HttpServletRequest request) {
        try {
            HttpSession session = request.getSession(false);
            if (session == null) {
                return;
            }
            Object user = session.getAttribute(Constants.SESSION_USER);
            if (user instanceof JahiaUser jahiaUser && !JahiaUserManagerService.isGuest(jahiaUser)) {
                service.getManager().recordRequest(session,
                        new UserIdentity(jahiaUser.getLocalPath(), jahiaUser.getName()), ClientInfo.of(request));
            }
        } catch (IllegalStateException e) {
            // The request ended its session, for example a logout.
            LOGGER.debug("The session ended during the request");
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Cannot record the request in the session list: {}", e.getClass().getName());
        }
    }
}
