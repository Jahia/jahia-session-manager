package org.jahia.community.sessionmanager.audit;

import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Posts the security events of the module on the OSGi event bus, for any module that keeps a
 * security log. The topic is {@value #TOPIC_PREFIX} followed by the event type. Every property is
 * a string with no control or format character. An event never holds a session ID, a token, or a
 * request or session object.
 * <p>
 * The delivery is asynchronous, so a slow consumer never delays the end of a session. With no
 * consumer, the event is lost without an error. The module also writes each event in its own log.
 */
public class AuditPublisher {

    public static final String TOPIC_PREFIX = "org/jahia/community/security/audit/";
    public static final String SESSION_TERMINATED = "SESSION_TERMINATED";
    public static final String USER_SESSIONS_TERMINATED = "USER_SESSIONS_TERMINATED";

    public static final String ACTOR = "actor";
    public static final String ACTOR_PATH = "actorPath";
    public static final String EFFECTIVE_USER = "effectiveUser";
    public static final String RELAYED = "relayed";
    public static final String SOURCE_IP = "sourceIp";
    public static final String TARGET = "target";
    public static final String PATH = "path";
    public static final String SESSION_REF = "sessionRef";
    public static final String COUNT = "count";
    public static final String OUTCOME = "outcome";
    public static final String DETAIL = "detail";
    public static final String REASON = "reason";
    public static final String NODE = "node";
    public static final String TIMESTAMP = "timestamp";

    /** The order of the properties in a log line. A property that is not in this list comes after them. */
    static final List<String> LOG_ORDER = List.of(ACTOR, ACTOR_PATH, EFFECTIVE_USER, RELAYED, SOURCE_IP, TARGET, PATH,
            SESSION_REF, COUNT, OUTCOME, DETAIL, REASON, NODE, TIMESTAMP);

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditPublisher.class);
    /**
     * The characters that can break a line or change how a reader shows it: the control characters
     * of Unicode (C0 and C1), its format characters, such as the right-to-left override, and its line
     * and paragraph separators.
     */
    private static final Pattern UNSAFE_CHARACTERS = Pattern.compile("[\\p{Cc}\\p{Cf}\\u2028\\u2029]");
    private static final Pattern BACKSLASH_OR_QUOTE = Pattern.compile("([\\\\\"])");

    private final Supplier<EventAdmin> eventAdmin;

    public AuditPublisher(Supplier<EventAdmin> eventAdmin) {
        this.eventAdmin = eventAdmin;
    }

    public void post(String type, Map<String, String> properties) {
        Map<String, String> clean = new HashMap<>();
        properties.forEach((key, value) -> {
            if (value != null && !value.isEmpty()) {
                clean.put(key, printable(value));
            }
        });
        if (LOGGER.isInfoEnabled()) {
            LOGGER.info("{}", logLine(type, clean));
        }
        EventAdmin admin = eventAdmin.get();
        if (admin != null) {
            try {
                admin.postEvent(new Event(TOPIC_PREFIX + type, clean));
            } catch (RuntimeException e) {
                LOGGER.warn("Cannot post the event {}: {}", type, e.toString());
            }
        }
    }

    /**
     * The log line of an event: the type, then each property as {@code key="value"}, in a fixed
     * order. A value cannot end its own quotes or start a line, so it cannot forge a property.
     */
    static String logLine(String type, Map<String, String> properties) {
        StringBuilder line = new StringBuilder(type);
        Map<String, String> others = new TreeMap<>(properties);
        for (String key : LOG_ORDER) {
            String value = others.remove(key);
            if (value != null) {
                line.append(' ').append(key).append('=').append(quoted(value));
            }
        }
        // The name of another property is not a constant of this class: quote it too.
        others.forEach((key, value) -> line.append(' ').append(quoted(key)).append('=').append(quoted(value)));
        return line.toString();
    }

    /**
     * A value for a log line, between quotes. A value can come from a client: each control or
     * format character becomes a space, and a backslash or a quote gets a backslash before it.
     */
    public static String quoted(String value) {
        if (value == null) {
            return "\"\"";
        }
        return '"' + BACKSLASH_OR_QUOTE.matcher(printable(value)).replaceAll("\\\\$1") + '"';
    }

    /** The value with a space in place of each control or format character, for a log line or an event. */
    private static String printable(String value) {
        return UNSAFE_CHARACTERS.matcher(value).replaceAll(" ");
    }
}
