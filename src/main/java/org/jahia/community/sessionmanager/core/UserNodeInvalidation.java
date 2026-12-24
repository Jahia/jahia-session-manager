package org.jahia.community.sessionmanager.core;

import org.jahia.api.Constants;

import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

/**
 * The two changes that the module makes on a user node, and no other change: it writes the time
 * before which the sessions of the user are invalid, and it removes the key of the "remember me"
 * cookie.
 */
final class UserNodeInvalidation {

    static final String INVALIDATE_SESSION_TIME = "j:invalidateSessionTime";

    private UserNodeInvalidation() {
    }

    /**
     * @param session            a session of the workspace to change
     * @param userKey            the JCR path of the user node
     * @param time               the sessions created before this time become invalid
     * @param rememberMeProperty the property that holds the key of the "remember me" cookie, or
     *                           {@code null} when Jahia names none
     * @return {@code true} when the node was changed and saved, {@code false} when the workspace
     *         has no user at this path
     * @throws RepositoryException when the node cannot be changed, for example a read-only node of
     *                             an external provider
     */
    static boolean apply(Session session, String userKey, long time, String rememberMeProperty)
            throws RepositoryException {
        Node user;
        try {
            user = session.getNode(userKey);
        } catch (PathNotFoundException e) {
            return false;
        }
        if (!user.isNodeType(Constants.JAHIANT_USER)) {
            return false;
        }
        user.setProperty(INVALIDATE_SESSION_TIME, String.valueOf(time));
        if (rememberMeProperty != null && user.hasProperty(rememberMeProperty)) {
            user.getProperty(rememberMeProperty).remove();
        }
        session.save();
        return true;
    }
}
