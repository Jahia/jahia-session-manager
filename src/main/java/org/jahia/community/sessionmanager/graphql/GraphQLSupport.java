package org.jahia.community.sessionmanager.graphql;

import graphql.schema.DataFetchingEnvironment;
import org.jahia.community.sessionmanager.SessionManagerService;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.modules.graphql.provider.dxm.util.ContextUtil;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

/** What the query and the mutation share. */
final class GraphQLSupport {

    /** The permission that every field of the module requires. */
    static final String PERMISSION = "sessionManagerAdmin";
    /**
     * Where the jahia-sudo module puts the real user of an elevated request. That name is internal
     * to jahia-sudo: when it changes, the event names the elevated account only.
     */
    static final String SUDO_REAL_USER = "org.jahia.community.sudo.realUser";

    private GraphQLSupport() {
    }

    static SessionManager manager() {
        SessionManagerService service = BundleUtils.getOsgiService(SessionManagerService.class, null);
        if (service == null || service.getManager() == null) {
            throw new DataFetchingException("The session manager is not started");
        }
        return service.getManager();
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
        JahiaUser current = JCRSessionFactory.getInstance().getCurrentUser();
        String running = current == null ? "" : current.getName();
        String real = request == null ? null : nameOf(request.getAttribute(SUDO_REAL_USER));
        String sourceIp = request == null ? "" : request.getRemoteAddr();
        if (real == null || real.equals(running)) {
            return new Actor(running, null, sourceIp);
        }
        return new Actor(real, running, sourceIp);
    }

    private static String nameOf(Object user) {
        if (user instanceof JahiaUser) {
            return ((JahiaUser) user).getName();
        }
        return user instanceof String ? (String) user : null;
    }
}
