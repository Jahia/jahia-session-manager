package org.jahia.community.sessionmanager.core;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.nodetype.ConstraintViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

public class UserNodeInvalidationTest {

    private static final String USER_TYPE = "jnt:user";
    private static final String MARKER = "j:invalidateSessionTime";
    private static final String REMEMBER_ME = "org.jahia.user.cookieauth.id";
    private static final long TIME = 1_766_566_800_000L;

    private final Session session = mock(Session.class);
    private final Node user = mock(Node.class);
    private final Property rememberMeKey = mock(Property.class);

    /** A user node without the key of a "remember me" cookie, as a JCR session gives it. */
    @Before
    public void aUserNode() throws RepositoryException {
        when(session.getNode(anyString())).thenThrow(new PathNotFoundException("no such node"));
        when(user.getProperty(anyString())).thenThrow(new PathNotFoundException("no such property"));
        // doReturn: the stub above throws when the test calls the method to stub it.
        doReturn(user).when(session).getNode(Fixtures.ALICE_KEY);
        when(user.isNodeType(USER_TYPE)).thenReturn(true);
    }

    private void theUserHasARememberMeKey() throws RepositoryException {
        when(user.hasProperty(REMEMBER_ME)).thenReturn(true);
        doReturn(rememberMeKey).when(user).getProperty(REMEMBER_ME);
    }

    @Test
    public void writesTheTimeOnTheUserNode() throws RepositoryException {
        boolean changed = UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        assertThat(changed).isTrue();
        verify(user).setProperty(MARKER, Long.toString(TIME));
        assertThat(UserNodeInvalidation.INVALIDATE_SESSION_TIME).isEqualTo(MARKER);
    }

    @Test
    public void removesTheKeyOfTheRememberMeCookie() throws RepositoryException {
        theUserHasARememberMeKey();

        UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        verify(rememberMeKey).remove();
    }

    @Test
    public void savesOnceAfterBothChanges() throws RepositoryException {
        theUserHasARememberMeKey();

        UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        InOrder order = inOrder(user, rememberMeKey, session);
        order.verify(user).setProperty(MARKER, Long.toString(TIME));
        order.verify(rememberMeKey).remove();
        order.verify(session).save();
    }

    @Test
    public void makesNoOtherChangeOnTheUserNode() throws RepositoryException {
        theUserHasARememberMeKey();

        UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        verify(user).isNodeType(USER_TYPE);
        verify(user).setProperty(MARKER, Long.toString(TIME));
        verify(user).hasProperty(REMEMBER_ME);
        verify(user).getProperty(REMEMBER_ME);
        verifyNoMoreInteractions(user);
        verify(session).getNode(Fixtures.ALICE_KEY);
        verify(session).save();
        verifyNoMoreInteractions(session);
    }

    @Test
    public void changesAUserWhoHasNoRememberMeKey() throws RepositoryException {
        boolean changed = UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        assertThat(changed).isTrue();
        verify(user, never()).getProperty(anyString());
        verify(session).save();
    }

    @Test
    public void changesAUserWhenJahiaNamesNoRememberMeProperty() throws RepositoryException {
        boolean changed = UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, null);

        assertThat(changed).isTrue();
        verify(user).setProperty(MARKER, Long.toString(TIME));
        verify(user, never()).hasProperty(any());
        verify(session).save();
    }

    @Test
    public void changesNothingWhenTheWorkspaceHasNoNodeAtThisPath() throws RepositoryException {
        boolean changed = UserNodeInvalidation.apply(session, "/users/no/such/user", TIME, REMEMBER_ME);

        assertThat(changed).isFalse();
        verify(session, never()).save();
    }

    @Test
    public void changesNothingOnANodeThatIsNotAUser() throws RepositoryException {
        when(user.isNodeType(USER_TYPE)).thenReturn(false);

        boolean changed = UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME);

        assertThat(changed).isFalse();
        verify(user, never()).setProperty(anyString(), anyString());
        verify(session, never()).save();
    }

    @Test
    public void failsWhenTheUserNodeIsReadOnly() throws RepositoryException {
        // A node of an external provider, such as LDAP, refuses the write.
        ConstraintViolationException refusal = new ConstraintViolationException("read-only node");
        when(user.setProperty(MARKER, Long.toString(TIME))).thenThrow(refusal);

        assertThatThrownBy(() -> UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME))
                .isSameAs(refusal);

        verify(session, never()).save();
    }

    @Test
    public void failsWhenTheSessionCannotSave() throws RepositoryException {
        RepositoryException fault = new RepositoryException("the repository is down");
        doThrow(fault).when(session).save();

        assertThatThrownBy(() -> UserNodeInvalidation.apply(session, Fixtures.ALICE_KEY, TIME, REMEMBER_ME))
                .isSameAs(fault);
    }
}
