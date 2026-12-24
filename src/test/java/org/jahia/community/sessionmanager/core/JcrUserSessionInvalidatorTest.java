package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import javax.jcr.RepositoryException;
import javax.jcr.nodetype.ConstraintViolationException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

public class JcrUserSessionInvalidatorTest {

    private static final String LIVE = "live";
    private static final String DEFAULT = "default";
    private static final String ADMINISTRATOR = "jdoe";
    private static final long TIME = 1_766_566_800_000L;

    /** The workspaces that have the user node. */
    private final Set<String> workspacesWithTheUser = new HashSet<>(Set.of(DEFAULT, LIVE));
    /** The fault of each workspace that refuses the write. */
    private final Map<String, Exception> faults = new HashMap<>();
    private final List<String> writes = new ArrayList<>();
    /** The current user of the thread at each write. */
    private final List<Optional<String>> usersAtWrite = new ArrayList<>();

    /** The current user of the thread: an administrator who has only the permission of the module. */
    private final AtomicReference<String> threadUser = new AtomicReference<>(ADMINISTRATOR);
    private final JcrUserSessionInvalidator invalidator = new JcrUserSessionInvalidator(this::write,
            new SystemWork<>(threadUser::get, threadUser::set));

    /** Answers as the write in a system session does: an exception when the node refuses the change. */
    private boolean write(String workspace, String userKey, long time) throws RepositoryException {
        writes.add(workspace + ":" + userKey + ":" + time);
        usersAtWrite.add(Optional.ofNullable(threadUser.get()));
        Exception fault = faults.get(workspace);
        if (fault instanceof RepositoryException refusal) {
            throw refusal;
        }
        if (fault instanceof RuntimeException failure) {
            throw failure;
        }
        return workspacesWithTheUser.contains(workspace);
    }

    @Test
    public void writesTheDefaultWorkspaceThenTheLiveWorkspace() {
        boolean marked = invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME);

        assertThat(marked).isTrue();
        assertThat(writes).containsExactly(DEFAULT + ":" + Fixtures.ALICE_KEY + ":" + TIME,
                LIVE + ":" + Fixtures.ALICE_KEY + ":" + TIME);
        assertThat(JcrUserSessionInvalidator.WORKSPACES).containsExactly(DEFAULT, LIVE);
    }

    @Test
    public void writesBothWorkspacesWithoutACurrentUserOnTheThread() {
        invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME);

        // With the administrator as the current user, Jahia publishes the user node for that user.
        assertThat(usersAtWrite).containsExactly(Optional.empty(), Optional.empty());
    }

    @Test
    public void givesTheAdministratorBackToTheThread() {
        invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME);

        assertThat(threadUser.get()).isEqualTo(ADMINISTRATOR);
    }

    @Test
    public void givesTheAdministratorBackToTheThreadWhenAWriteFails() {
        faults.put(DEFAULT, new IllegalStateException("Jahia is not started"));
        faults.put(LIVE, new RepositoryException("the repository is down"));

        invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME);

        assertThat(threadUser.get()).isEqualTo(ADMINISTRATOR);
    }

    @Test
    public void tellsThatAUserOfOneWorkspaceOnlyWasChanged() {
        workspacesWithTheUser.remove(DEFAULT);

        assertThat(invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME)).isTrue();
    }

    @Test
    public void tellsThatNothingWasChangedWhenNoWorkspaceHasTheUser() {
        workspacesWithTheUser.clear();

        assertThat(invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME)).isFalse();
    }

    @Test
    public void reportsAReadOnlyUserNode() {
        // A node of an external provider, such as LDAP, refuses the write in both workspaces.
        faults.put(DEFAULT, new ConstraintViolationException("read-only node"));
        faults.put(LIVE, new ConstraintViolationException("read-only node"));

        assertThat(invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME)).isFalse();
    }

    @Test
    public void reportsAFailureOfTheLiveWorkspaceEvenWhenTheDefaultWorkspaceWasChanged() {
        faults.put(LIVE, new RepositoryException("the repository is down"));

        // Jahia reads the live workspace first: the result must not hide this failure.
        assertThat(invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME)).isFalse();
    }

    @Test
    public void stillWritesTheLiveWorkspaceWhenTheDefaultWorkspaceFails() {
        faults.put(DEFAULT, new RepositoryException("the repository is down"));

        boolean marked = invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME);

        assertThat(marked).isFalse();
        assertThat(writes).hasSize(2);
    }

    @Test
    public void reportsAnUncheckedFailureOfAWrite() {
        faults.put(LIVE, new IllegalStateException("Jahia is not started"));

        assertThat(invalidator.invalidateSessionsBefore(Fixtures.ALICE_KEY, TIME)).isFalse();
    }
}
