package org.jahia.community.sessionmanager;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.junit.After;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.event.EventAdmin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class SessionManagerServiceTest {

    private static final Actor ADMIN = new Actor("root", "/users/root", null, "203.0.113.5", true);
    /** A reference that no session has: the manager then posts one event. */
    private static final String UNKNOWN_REF = SessionRefs.refOf("unknown");

    private static final String GENERATED = "unnamed-0a1b2c3d";
    /** The most characters of a generated name: the page and the events show it. */
    private static final int MAX_GENERATED_LENGTH = 16;

    private final SessionManagerService service = new SessionManagerService();
    private final EventAdmin eventAdmin = mock(EventAdmin.class);
    /** The generated names that the service warned about. */
    private final List<String> warnings = new ArrayList<>();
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

    private static Supplier<String> noGeneratedName() {
        return () -> {
            throw new AssertionError("The service must not generate a name");
        };
    }

    @Test
    public void keepsTheStandaloneNameWhenClusterModeIsOff() {
        String withoutId = SessionManagerService.nodeName(false, null, noGeneratedName(), warnings::add);
        // Jahia sets the property on a standalone server too: the name must not depend on it.
        String withId = SessionManagerService.nodeName(false, "jahiaServer1", noGeneratedName(), warnings::add);

        assertThat(withoutId).isEqualTo(SessionManagerService.STANDALONE_NODE);
        assertThat(withId).isEqualTo(SessionManagerService.STANDALONE_NODE);
        assertThat(warnings).isEmpty();
    }

    @Test
    public void usesTheServerIdInClusterMode() {
        String node = SessionManagerService.nodeName(true, "dx-node-1", noGeneratedName(), warnings::add);

        assertThat(node).isEqualTo("dx-node-1");
        assertThat(warnings).isEmpty();
    }

    @Test
    public void usesAGeneratedNameAndWarnsOnceInClusterModeWithoutAServerId() {
        String node = SessionManagerService.nodeName(true, null, () -> GENERATED, warnings::add);

        assertThat(node).isEqualTo(GENERATED);
        assertThat(warnings).containsExactly(GENERATED);
    }

    // The default jahia.node.properties has the property with no value: Jahia then sets it to an empty text.
    @Test
    public void takesAnEmptyOrBlankServerIdForAMissingOne() {
        String empty = SessionManagerService.nodeName(true, "", () -> GENERATED, warnings::add);
        String blank = SessionManagerService.nodeName(true, "  ", () -> GENERATED, warnings::add);

        assertThat(empty).isEqualTo(GENERATED);
        assertThat(blank).isEqualTo(GENERATED);
        assertThat(warnings).containsExactly(GENERATED, GENERATED);
    }

    @Test
    public void neverGivesTheStandaloneNameToAClusterNode() {
        String node = SessionManagerService.nodeName(true, null, SessionManagerService::generatedNodeName,
                warnings::add);

        assertThat(node).isNotEqualTo(SessionManagerService.STANDALONE_NODE);
    }

    @Test
    public void generatesADifferentShortNameForEachNode() {
        String first = SessionManagerService.generatedNodeName();
        String second = SessionManagerService.generatedNodeName();

        assertThat(first).isNotEqualTo(second).matches("unnamed-[0-9a-f]{8}")
                .hasSizeLessThanOrEqualTo(MAX_GENERATED_LENGTH);
        assertThat(second).matches("unnamed-[0-9a-f]{8}");
    }

    @Test
    public void namesTheMissingPropertyInTheWarning() {
        assertThat(SessionManagerService.MISSING_SERVER_ID_WARNING).contains("cluster.node.serverId")
                .contains("{}");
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
