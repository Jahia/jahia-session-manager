package org.jahia.community.sessionmanager.core;

import org.jahia.api.Constants;
import org.jahia.services.content.decorator.JCRUserNode;

import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Optional;

/**
 * Tells whether a JCR path is the path of the {@code root} user.
 * <p>
 * The check reads the user node itself, so that it can tell a user that does not exist from a
 * repository that cannot answer. The user service of the Jahia core gives no user in both cases,
 * and a check on its answer would take a fault for a user who is not {@code root}.
 */
final class RootUserCheck {

    /** A user can exist in one workspace only: the check reads both, in this order. */
    static final List<String> WORKSPACES = List.of(Constants.LIVE_WORKSPACE, Constants.EDIT_WORKSPACE);

    private final NodeIdentifierReader reader;

    RootUserCheck(NodeIdentifierReader reader) {
        this.reader = reader;
    }

    /** Reads the identifier of a node with the rights of the system. */
    @FunctionalInterface
    interface NodeIdentifierReader {

        /**
         * @throws PathNotFoundException when the workspace has no node at this path
         * @throws RepositoryException   when the repository cannot answer
         */
        String identifierOf(String workspace, String path) throws RepositoryException;
    }

    /**
     * @return {@code true} when the node at this path is the node of {@code root} in a workspace,
     *         {@code false} when no workspace has such a node: the user does not exist, or the
     *         user is not {@code root}
     * @throws IllegalStateException when the repository cannot answer for a workspace: the caller
     *                               does not know, and must not take the user for another user
     */
    boolean isRoot(String userKey) {
        for (String workspace : WORKSPACES) {
            Optional<String> identifier = identifierIn(workspace, userKey);
            if (identifier.filter(JCRUserNode.ROOT_USER_UUID::equals).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private Optional<String> identifierIn(String workspace, String userKey) {
        try {
            return Optional.ofNullable(reader.identifierOf(workspace, userKey));
        } catch (PathNotFoundException e) {
            // No such user in this workspace. The sessions of a deleted user can still be ended.
            return Optional.empty();
        } catch (RepositoryException e) {
            throw new IllegalStateException("Cannot read the user node in the " + workspace + " workspace", e);
        }
    }
}
