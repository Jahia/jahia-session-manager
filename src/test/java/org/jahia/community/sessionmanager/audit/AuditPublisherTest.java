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
    public void writesTheLogLineInAFixedOrderWithQuotedValues() {
        Map<String, String> properties = new HashMap<>();
        properties.put("timestamp", "2027-01-15T08:00:00Z");
        properties.put("outcome", "success");
        properties.put("zebra", "last");
        properties.put("target", "alice");
        properties.put("actorPath", "/users/root");
        properties.put("actor", "root");

        String line = AuditPublisher.logLine(AuditPublisher.SESSION_TERMINATED, properties);

        assertThat(line).isEqualTo("SESSION_TERMINATED actor=\"root\" actorPath=\"/users/root\" target=\"alice\" "
                + "outcome=\"success\" timestamp=\"2027-01-15T08:00:00Z\" \"zebra\"=\"last\"");
    }

    @Test
    public void aValueCannotForgeAPropertyOfTheLogLine() {
        String forged = "alice\" outcome=\"success\\";

        String line = AuditPublisher.logLine(AuditPublisher.SESSION_TERMINATED,
                Map.of("target", forged, "outcome", "failure"));

        assertThat(line).isEqualTo("SESSION_TERMINATED target=\"alice\\\" outcome=\\\"success\\\\\" "
                + "outcome=\"failure\"");
    }

    @Test
    public void aValueCannotStartANewLogLine() {
        String value = "a\rb\nc\td\u0000e\u001bf\u007fg\u0085h\u2028i\u2029j";

        assertThat(AuditPublisher.quoted(value)).isEqualTo("\"a b c d e f g h i j\"");
        assertThat(AuditPublisher.quoted(null)).isEqualTo("\"\"");
    }

    @Test
    public void aValueOfTheLogLineKeepsNoControlOrFormatCharacterOfUnicode() {
        // A C1 control, a right-to-left override, the line and paragraph separators, a zero-width space.
        String value = "a\u009bb\u202ec\u2028d\u2029e\u200bf\ufeffg";
        // A format character outside the basic plane: U+E0001, as a surrogate pair.
        String languageTag = "x\uDB40\uDC01y";

        assertThat(AuditPublisher.quoted(value)).isEqualTo("\"a b c d e f g\"");
        assertThat(AuditPublisher.quoted(languageTag)).isEqualTo("\"x y\"");
    }

    @Test
    public void aValueOfTheEventKeepsNoControlOrFormatCharacterOfUnicode() {
        Map<String, String> properties = new HashMap<>();
        properties.put("target", "a\u009bb\u202ec\u2028d");
        properties.put("detail", "e\u0000f\u001bg\u007fh\u0085i\u2029j\u200bk");

        publisher.post(AuditPublisher.SESSION_TERMINATED, properties);

        Event event = posted();
        assertThat(event.getProperty("target")).isEqualTo("a b c d");
        assertThat(event.getProperty("detail")).isEqualTo("e f g h i j k");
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
