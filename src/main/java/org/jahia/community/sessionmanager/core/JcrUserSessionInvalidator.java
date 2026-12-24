package org.jahia.community.sessionmanager.core;

import org.jahia.api.Constants;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.settings.SettingsBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.List;

/**
 * Uses the mechanism of the Jahia core: the session valve refuses a session created before the
 * {@code j:invalidateSessionTime} of its user. The JCR replicates the property, so it works on
 * every cluster node.
 * <p>
 * It also removes the key of the "remember me" cookie. Without that, the cookie signs the user in
 * again at the next request.
 * <p>
 * Both changes are the work of the system, and not of the administrator who asks for them: the
 * caller checked the right of the administrator, and the security event names the administrator.
 */
public class JcrUserSessionInvalidator implements UserSessionInvalidator {

    /**
     * Jahia reads the user node in the live workspace, and in the default workspace when the live
     * workspace has no such user. The module writes both, the default workspace first: Jahia then
     * publishes the user node, and the write in the live workspace does not depend on that.
     */
    static final List<String> WORKSPACES = List.of(Constants.EDIT_WORKSPACE, Constants.LIVE_WORKSPACE);

    private static final Logger LOGGER = LoggerFactory.getLogger(JcrUserSessionInvalidator.class);

    private final RootUserCheck rootUserCheck = new RootUserCheck(JcrUserSessionInvalidator::identifierOf);
    private final UserNodeWriter writer;
    private final SystemWork<?> systemWork;

    public JcrUserSessionInvalidator() {
        this(JcrUserSessionInvalidator::writeIn, SystemWork.ofJahia());
    }

    JcrUserSessionInvalidator(UserNodeWriter writer, SystemWork<?> systemWork) {
        this.writer = writer;
        this.systemWork = systemWork;
    }

    /** Makes the two changes on the user node of one workspace, with the rights of the system. */
    @FunctionalInterface
    interface UserNodeWriter {

        /**
         * @return {@code true} when the node was changed, {@code false} when the workspace has no
         *         such user
         * @throws RepositoryException when the node cannot be changed
         */
        boolean write(String workspace, String userKey, long time) throws RepositoryException;
    }

    /** What a workspace answered to the write. */
    private enum Outcome { CHANGED, ABSENT, FAILED }

    @Override
    public boolean invalidateSessionsBefore(String userKey, long time) {
        // Without a current user on the thread, Jahia publishes the change as the system too.
        List<Outcome> outcomes = systemWork.call(() -> WORKSPACES.stream()
                .map(workspace -> invalidateIn(workspace, userKey, time)).toList());
        // A user can be absent from one workspace. A failed write in either one is a failure.
        return outcomes.contains(Outcome.CHANGED) && !outcomes.contains(Outcome.FAILED);
    }

    private Outcome invalidateIn(String workspace, String userKey, long time) {
        try {
            return writer.write(workspace, userKey, time) ? Outcome.CHANGED : Outcome.ABSENT;
        } catch (RepositoryException | RuntimeException e) {
            if (LOGGER.isWarnEnabled()) {
                LOGGER.warn("Cannot invalidate the sessions of {} in the {} workspace: {}",
                        AuditPublisher.quoted(userKey), workspace, AuditPublisher.quoted(e.toString()));
            }
            return Outcome.FAILED;
        }
    }

    /** Changes the node in a system session: the right of the administrator is not the right to edit a user. */
    private static boolean writeIn(String workspace, String userKey, long time) throws RepositoryException {
        String rememberMeProperty = SettingsBean.getInstance().getCookieAuthConfig().getUserPropertyName();
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, workspace, null,
                session -> UserNodeInvalidation.apply(session, userKey, time, rememberMeProperty));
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
        return rootUserCheck.isRoot(userKey);
    }

    /** Reads the node in a system session: a fault of the repository reaches the caller as an exception. */
    private static String identifierOf(String workspace, String path) throws RepositoryException {
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, workspace, null,
                session -> session.getNode(path).getIdentifier());
    }
}
