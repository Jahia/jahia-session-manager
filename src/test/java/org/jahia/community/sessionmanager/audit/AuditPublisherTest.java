package org.jahia.community.sessionmanager.audit;

import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class AuditPublisherTest {

    private final EventAdmin eventAdmin = mock(EventAdmin.class);
    private final AuditPublisher publisher = new AuditPublisher(() -> eventAdmin);

    private Event posted() {
        ArgumentCaptor<Event> event = ArgumentCaptor.forClass(Event.class);
        verify(eventAdmin).postEvent(event.capture());
        return event.getValue();
    }

    @Test
    public void postsTheEventAsynchronouslyOnTheSharedTopic() {
        publisher.post(AuditPublisher.SESSION_TERMINATED, Map.of("actor", "root", "outcome", "success"));

        Event event = posted();
        assertThat(event.getTopic()).isEqualTo("org/jahia/community/security/audit/SESSION_TERMINATED");
        assertThat(event.getProperty("actor")).isEqualTo("root");
        assertThat(event.getProperty("outcome")).isEqualTo("success");
        verify(eventAdmin, never()).sendEvent(any());
    }

    @Test
    public void leavesOutThePropertiesWithNoValue() {
        Map<String, String> properties = new HashMap<>();
        properties.put("actor", "root");
        properties.put("effectiveUser", null);
        properties.put("detail", "");

        publisher.post(AuditPublisher.SESSION_TERMINATED, properties);

        assertThat(posted().getPropertyNames()).contains("actor").doesNotContain("effectiveUser", "detail");
    }

    @Test
    public void keepsAValueOnOneLine() {
        publisher.post(AuditPublisher.SESSION_TERMINATED, Map.of("target", "alice\r\nFAKE entry\tx"));

        assertThat(posted().getProperty("target")).isEqualTo("alice  FAKE entry x");
    }

    @Test
    public void worksWithoutTheEventService() {
        AuditPublisher alone = new AuditPublisher(() -> null);

        assertThatCode(() -> alone.post(AuditPublisher.SESSION_TERMINATED, Map.of("actor", "root")))
                .doesNotThrowAnyException();
    }

    @Test
    public void aFailureOfTheEventServiceDoesNotStopTheCaller() {
        doThrow(new IllegalStateException("stopped")).when(eventAdmin).postEvent(any());

        assertThatCode(() -> publisher.post(AuditPublisher.SESSION_TERMINATED, Map.of("actor", "root")))
                .doesNotThrowAnyException();
    }
}
