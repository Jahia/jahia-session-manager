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
import javax.servlet.http.HttpSession;
import java.io.IOException;

/**
 * Records each request of a signed-in user. A session listener cannot do this: it gets no
 * request, so it knows neither the address nor the user agent of the client.
 * <p>
 * The filter reads the session after the request, because a login creates the session during the
 * request. Before the request, it invalidates a session that an administrator ended. It never
 * creates a session, and it never stops a request.
 */
@Component(service = AbstractServletFilter.class, immediate = true)
public class SessionTrackingFilter extends AbstractServletFilter {

    /**
     * After the session filters of distributed-sessions (-5.6 and -5.5), so that the filter sees
     * the shared session. Before the filter of the Jahia core that signs the user in (-1), so
     * that a request with an ended session runs as the guest user.
     */
    static final float ORDER = -1.5f;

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
        if (request instanceof HttpServletRequest) {
            refuseRevoked((HttpServletRequest) request);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (request instanceof HttpServletRequest) {
                recordRequest((HttpServletRequest) request);
            }
        }
    }

    @Override
    public void destroy() {
        // Nothing to release.
    }

    /** Invalidates the session of the request when an administrator ended it. */
    private void refuseRevoked(HttpServletRequest request) {
        try {
            HttpSession session = request.getSession(false);
            if (session != null && service.getManager().isRevoked(session.getId(), session.getCreationTime())) {
                session.invalidate();
            }
        } catch (IllegalStateException e) {
            LOGGER.debug("The session had already ended");
        } catch (RuntimeException | LinkageError e) {
            // The message can carry the session ID: log the class only.
            LOGGER.warn("Cannot check whether the session was ended: {}", e.getClass().getName());
        }
    }

    private void recordRequest(HttpServletRequest request) {
        try {
            HttpSession session = request.getSession(false);
            if (session == null) {
                return;
            }
            Object user = session.getAttribute(Constants.SESSION_USER);
            if (user instanceof JahiaUser && !JahiaUserManagerService.isGuest((JahiaUser) user)) {
                JahiaUser jahiaUser = (JahiaUser) user;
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
