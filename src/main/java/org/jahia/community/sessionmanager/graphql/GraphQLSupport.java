package org.jahia.community.sessionmanager.graphql;

import graphql.schema.DataFetchingEnvironment;
import org.jahia.community.sessionmanager.SessionManagerService;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.modules.graphql.provider.dxm.util.ContextUtil;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import java.util.function.Supplier;

/** What the query and the mutation share. */
final class GraphQLSupport {

    /** The permission that every field of the module requires. */
    static final String PERMISSION = "sessionManagerAdmin";
    /**
     * Where the jahia-sudo module puts the real user of an elevated request. That name is internal
     * to jahia-sudo: when it changes, the event names the elevated account only.
     */
    static final String SUDO_REAL_USER = "org.jahia.community.sudo.realUser";

    private static final Logger LOGGER = LoggerFactory.getLogger(GraphQLSupport.class);

    private GraphQLSupport() {
    }

    static SessionManager manager() {
        return manager(GraphQLSupport::service);
    }

    static SessionManager manager(Supplier<SessionManagerService> lookup) {
        SessionManagerService service = lookup.get();
        if (service == null || service.getManager() == null) {
            throw new DataFetchingException("The session manager is not started");
        }
        return service.getManager();
    }

    /**
     * The session manager, for a request to end sessions. The session manager posts the events:
     * without it, the log of the module names who made the request.
     */
    static SessionManager managerFor(Actor actor, Supplier<SessionManagerService> lookup) {
        try {
            return manager(lookup);
        } catch (DataFetchingException e) {
            if (LOGGER.isWarnEnabled()) {
                LOGGER.warn("A request to end sessions gets no answer, the session manager is not started: actor={} "
                        + "sourceIp={}", AuditPublisher.quoted(actor.name()), AuditPublisher.quoted(actor.sourceIp()));
            }
            throw e;
        }
    }

    static SessionManagerService service() {
        return BundleUtils.getOsgiService(SessionManagerService.class, null);
    }

    static HttpServletRequest request(DataFetchingEnvironment environment) {
        return environment == null ? null : ContextUtil.getHttpServletRequest(environment.getGraphQlContext());
    }

    /** @return the reference of the session of this request, or {@code null} */
    static String currentRef(HttpServletRequest request) {
        HttpSession session = request == null ? null : request.getSession(false);
        return session == null ? null : SessionRefs.refOf(session.getId());
    }

    static Actor actor(HttpServletRequest request) {
        return actor(JCRSessionFactory.getInstance().getCurrentUser(), request);
    }

    /**
     * @param current the user that the request runs as
     * @return the administrator of the request. The administrator is {@code root} only when the
     *         request runs as {@code root} and has no real-user attribute. With the attribute, the
     *         request is elevated, whatever the value: the attribute can hold a name only, and a
     *         name does not prove that the real user is {@code root}.
     */
    static Actor actor(JahiaUser current, HttpServletRequest request) {
        String running = current == null ? "" : current.getName();
        Object realUser = request == null ? null : request.getAttribute(SUDO_REAL_USER);
        String sourceIp = request == null ? "" : request.getRemoteAddr();
        if (realUser == null) {
            return new Actor(running, pathOf(current), null, sourceIp, current != null && current.isRoot());
        }
        String real = nameOf(realUser);
        if (real == null || real.isEmpty()) {
            // The real user is not known: name the running account, and still mark the elevation.
            return new Actor(running, pathOf(current), running, sourceIp, false);
        }
        return new Actor(real, pathOf(realUser), running, sourceIp, false);
    }

    private static String nameOf(Object user) {
        if (user instanceof JahiaUser jahiaUser) {
            return jahiaUser.getName();
        }
        return user instanceof String name ? name : null;
    }

    /** @return the local JCR path of the user, or {@code null} when the value is not a user object */
    private static String pathOf(Object user) {
        return user instanceof JahiaUser jahiaUser ? jahiaUser.getLocalPath() : null;
    }
}
