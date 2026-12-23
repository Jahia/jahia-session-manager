package org.jahia.community.sessionmanager.audit;

import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Posts the security events of the module on the OSGi event bus, for any module that keeps a
 * security log. The topic is {@value #TOPIC_PREFIX} followed by the event type. Every property is
 * a string. An event never holds a session ID, a token, or a request or session object.
 * <p>
 * The delivery is asynchronous, so a slow consumer never delays the end of a session. With no
 * consumer, the event is lost without an error. The module also writes each event in its own log.
 */
public class AuditPublisher {

    public static final String TOPIC_PREFIX = "org/jahia/community/security/audit/";
    public static final String SESSION_TERMINATED = "SESSION_TERMINATED";
    public static final String USER_SESSIONS_TERMINATED = "USER_SESSIONS_TERMINATED";

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditPublisher.class);

    private final Supplier<EventAdmin> eventAdmin;

    public AuditPublisher(Supplier<EventAdmin> eventAdmin) {
        this.eventAdmin = eventAdmin;
    }

    public void post(String type, Map<String, String> properties) {
        Map<String, String> clean = new HashMap<>();
        properties.forEach((key, value) -> {
            if (value != null && !value.isEmpty()) {
                clean.put(key, singleLine(value));
            }
        });
        LOGGER.info("{} {}", type, clean);
        EventAdmin admin = eventAdmin.get();
        if (admin != null) {
            try {
                admin.postEvent(new Event(TOPIC_PREFIX + type, clean));
            } catch (RuntimeException e) {
                LOGGER.warn("Cannot post the event {}: {}", type, e.toString());
            }
        }
    }

    /** A value can come from a client, so it must not start a new line in a log. */
    /** @return the value without a line break or a tab, so that it cannot forge a log line */
    public static String singleLine(String value) {
        return value.replaceAll("[\\r\\n\\t]", " ");
    }
}
