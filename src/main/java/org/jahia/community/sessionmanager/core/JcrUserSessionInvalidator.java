package org.jahia.community.sessionmanager.core;

import org.jahia.api.Constants;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.settings.SettingsBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;

/**
 * Uses the mechanism of the Jahia core: the session valve refuses a session created before the
 * {@code j:invalidateSessionTime} of its user. The JCR replicates the property, so it works on
 * every cluster node.
 * <p>
 * It also removes the key of the "remember me" cookie. Without that, the cookie signs the user in
 * again at the next request.
 */
public class JcrUserSessionInvalidator implements UserSessionInvalidator {

    static final String INVALIDATE_SESSION_TIME = "j:invalidateSessionTime";

    private static final Logger LOGGER = LoggerFactory.getLogger(JcrUserSessionInvalidator.class);
    private static final String[] WORKSPACES = {Constants.EDIT_WORKSPACE, Constants.LIVE_WORKSPACE};

    @Override
    public boolean invalidateSessionsBefore(String userKey, long time) {
        boolean changed = false;
        boolean failed = false;
        for (String workspace : WORKSPACES) {
            Boolean result = invalidateIn(workspace, userKey, time);
            // A user can be absent from one workspace. A failed write in either one is a failure.
            failed |= result == null;
            changed |= Boolean.TRUE.equals(result);
        }
        return changed && !failed;
    }

    /**
     * @return {@code TRUE} when the node was changed, {@code FALSE} when the workspace has no such
     *         user, {@code null} when the write failed
     */
    @SuppressWarnings("java:S2447") // Three states: null is the failure.
    private static Boolean invalidateIn(String workspace, String userKey, long time) {
        try {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, workspace, null,
                    session -> writeInvalidation(session, userKey, time));
        } catch (RepositoryException | RuntimeException e) {
            if (LOGGER.isWarnEnabled()) {
                LOGGER.warn("Cannot invalidate the sessions of {} in the {} workspace: {}",
                        AuditPublisher.quoted(userKey), workspace, AuditPublisher.quoted(e.toString()));
            }
            return null;
        }
    }

    private static Boolean writeInvalidation(JCRSessionWrapper session, String userKey, long time)
            throws RepositoryException {
        JCRNodeWrapper user;
        try {
            user = session.getNode(userKey);
        } catch (PathNotFoundException e) {
            return Boolean.FALSE;
        }
        if (!user.isNodeType(Constants.JAHIANT_USER)) {
            return Boolean.FALSE;
        }
        user.setProperty(INVALIDATE_SESSION_TIME, String.valueOf(time));
        String rememberMeProperty = SettingsBean.getInstance().getCookieAuthConfig().getUserPropertyName();
        if (rememberMeProperty != null && user.hasProperty(rememberMeProperty)) {
            user.getProperty(rememberMeProperty).remove();
        }
        session.save();
        return Boolean.TRUE;
    }

    @Override
    public UserIdentity lookup(String userKey) {
        JCRUserNode user = JahiaUserManagerService.getInstance().lookupUserByPath(userKey);
        if (user == null || JahiaUserManagerService.GUEST_USERNAME.equals(user.getName())) {
            // The guest user has no session to end.
            return null;
        }
        return new UserIdentity(user.getPath(), user.getName());
    }

    @Override
    public boolean isRootUser(String userKey) {
        JCRUserNode user = JahiaUserManagerService.getInstance().lookupUserByPath(userKey);
        return user != null && user.isRoot();
    }
}
