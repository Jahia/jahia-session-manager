package org.jahia.community.sessionmanager;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.junit.After;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.event.EventAdmin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class SessionManagerServiceTest {

    private static final Actor ADMIN = new Actor("root", "/users/root", null, "203.0.113.5", true);
    /** A reference that no session has: the manager then posts one event. */
    private static final String UNKNOWN_REF = SessionRefs.refOf("unknown");

    private final SessionManagerService service = new SessionManagerService();
    private final EventAdmin eventAdmin = mock(EventAdmin.class);
    private boolean isActive;

    private void activate() {
        service.activate(mock(BundleContext.class));
        isActive = true;
    }

    @After
    public void tearDown() {
        if (isActive) {
            service.deactivate();
        }
    }

    @Test
    public void hasNoManagerBeforeItIsActivated() {
        assertThat(service.getManager()).isNull();
    }

    @Test
    public void buildsTheManagerOfAStandaloneNodeWhenItIsActivated() {
        activate();

        assertThat(service.getManager()).isNotNull();
        assertThat(service.getManager().getNode()).isEqualTo(SessionManagerService.STANDALONE_NODE);
        assertThat(service.getManager().isClusterWide()).isFalse();
        assertThat(service.getManager().isDistributed()).isFalse();
    }

    @Test
    public void postsTheEventsToTheEventAdminThatIsBound() {
        service.setEventAdmin(eventAdmin);
        activate();

        service.getManager().terminateSession(UNKNOWN_REF, ADMIN);

        verify(eventAdmin).postEvent(any());
    }

    @Test
    public void postsNoEventAfterTheEventAdminIsUnbound() {
        service.setEventAdmin(eventAdmin);
        activate();
        service.unsetEventAdmin(eventAdmin);

        service.getManager().terminateSession(UNKNOWN_REF, ADMIN);

        verify(eventAdmin, never()).postEvent(any());
    }

    @Test
    public void keepsTheEventAdminWhenAnotherOneIsUnbound() {
        service.setEventAdmin(eventAdmin);
        activate();
        service.unsetEventAdmin(mock(EventAdmin.class));

        service.getManager().terminateSession(UNKNOWN_REF, ADMIN);

        verify(eventAdmin).postEvent(any());
    }
}
