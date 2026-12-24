package org.jahia.community.sessionmanager.core;

import org.jahia.services.content.decorator.JCRUserNode;
import org.junit.Test;

import javax.jcr.AccessDeniedException;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class RootUserCheckTest {

    private static final String LIVE = "live";
    private static final String DEFAULT = "default";
    private static final String OTHER_IDENTIFIER = "0f6a3c9e-5a41-4f6e-9a55-6f7f6a1f0c11";

    /** The identifier of the node at a path, for each workspace that has the node. */
    private final Map<String, String> identifiers = new HashMap<>();
    /** The fault of each workspace that cannot answer. */
    private final Map<String, RepositoryException> faults = new HashMap<>();
    private final List<String> workspacesRead = new ArrayList<>();
    private final RootUserCheck check = new RootUserCheck(this::identifierOf);

    /** Answers as a JCR session does: an exception for a missing node, and another one for a fault. */
    private String identifierOf(String workspace, String path) throws RepositoryException {
        workspacesRead.add(workspace);
        RepositoryException fault = faults.get(workspace);
        if (fault != null) {
            throw fault;
        }
        String identifier = identifiers.get(workspace + path);
        if (identifier == null) {
            throw new PathNotFoundException(path);
        }
        return identifier;
    }

    private void node(String workspace, String path, String identifier) {
        identifiers.put(workspace + path, identifier);
    }

    @Test
    public void readsTheLiveWorkspaceThenTheDefaultWorkspace() {
        check.isRoot(Fixtures.ALICE_KEY);

        assertThat(workspacesRead).containsExactly(LIVE, DEFAULT);
        assertThat(RootUserCheck.WORKSPACES).containsExactly(LIVE, DEFAULT);
    }

    @Test
    public void tellsThatTheNodeOfRootIsRoot() {
        node(LIVE, Fixtures.ROOT_KEY, JCRUserNode.ROOT_USER_UUID);
        node(DEFAULT, Fixtures.ROOT_KEY, JCRUserNode.ROOT_USER_UUID);

        assertThat(check.isRoot(Fixtures.ROOT_KEY)).isTrue();
    }

    @Test
    public void tellsThatRootIsRootWhenOnlyTheDefaultWorkspaceHasTheNode() {
        node(DEFAULT, Fixtures.ROOT_KEY, JCRUserNode.ROOT_USER_UUID);

        assertThat(check.isRoot(Fixtures.ROOT_KEY)).isTrue();
    }

    @Test
    public void tellsThatAnotherNodeIsNotRoot() {
        node(LIVE, Fixtures.ALICE_KEY, OTHER_IDENTIFIER);
        node(DEFAULT, Fixtures.ALICE_KEY, OTHER_IDENTIFIER);

        assertThat(check.isRoot(Fixtures.ALICE_KEY)).isFalse();
    }

    @Test
    public void tellsThatAUserWhoIsAbsentFromBothWorkspacesIsNotRoot() {
        node(LIVE, Fixtures.ROOT_KEY, JCRUserNode.ROOT_USER_UUID);

        // The user was deleted: an administrator can still end the sessions that the user left.
        assertThat(check.isRoot(Fixtures.ALICE_KEY)).isFalse();
    }

    @Test
    public void failsWhenTheLiveWorkspaceCannotAnswer() {
        RepositoryException fault = new RepositoryException("the repository is down");
        faults.put(LIVE, fault);
        node(DEFAULT, Fixtures.ALICE_KEY, OTHER_IDENTIFIER);

        assertThatThrownBy(() -> check.isRoot(Fixtures.ALICE_KEY)).isInstanceOf(IllegalStateException.class)
                .hasCause(fault);
    }

    @Test
    public void failsWhenTheDefaultWorkspaceCannotAnswerAndTheLiveWorkspaceHasNoNode() {
        RepositoryException fault = new RepositoryException("the repository is down");
        faults.put(DEFAULT, fault);

        assertThatThrownBy(() -> check.isRoot(Fixtures.ROOT_KEY)).isInstanceOf(IllegalStateException.class)
                .hasCause(fault);
    }

    @Test
    public void failsWhenTheDefaultWorkspaceCannotAnswerEvenWhenTheLiveNodeIsNotRoot() {
        faults.put(DEFAULT, new RepositoryException("the repository is down"));
        node(LIVE, Fixtures.ALICE_KEY, OTHER_IDENTIFIER);

        assertThatThrownBy(() -> check.isRoot(Fixtures.ALICE_KEY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void takesOnlyAMissingPathForAnAbsentUser() {
        // Another exception of the repository is a fault, whatever its type.
        faults.put(LIVE, new AccessDeniedException("no right to read"));

        assertThatThrownBy(() -> check.isRoot(Fixtures.ALICE_KEY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void neverPutsTheUserKeyInTheMessageOfItsFailure() {
        faults.put(LIVE, new RepositoryException("the repository is down"));

        assertThatThrownBy(() -> check.isRoot(Fixtures.ALICE_KEY)).hasMessageContaining(LIVE)
                .hasMessageNotContaining(Fixtures.ALICE_KEY);
    }

    @Test
    public void letsAnUncheckedFailureOfTheReaderReachTheCaller() {
        RootUserCheck broken = new RootUserCheck((workspace, path) -> {
            throw new UnsupportedOperationException("Jahia is not started");
        });

        assertThatThrownBy(() -> broken.isRoot(Fixtures.ROOT_KEY)).isInstanceOf(UnsupportedOperationException.class);
    }
}
