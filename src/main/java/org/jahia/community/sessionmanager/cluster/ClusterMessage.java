package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionRecord;
import org.jahia.community.sessionmanager.core.SessionRefs;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * One message of the cluster topic: a type and its fields. Immutable.
 * <p>
 * The text is the prefix of the type, then the fields, with a {@code :} between two fields. Each
 * field is in Base64 with the URL alphabet and no padding, so a field can hold any character, a
 * {@code :} included. {@link #decode(String)} is strict: it gives a message only when the text
 * has the exact fields of its type and each field has a valid value.
 */
public final class ClusterMessage {

    /** The most characters of the text of a message. */
    static final int MAX_LENGTH = 16_384;
    /** The most characters of a node name or of a user name in a message. */
    static final int MAX_NAME_LENGTH = 256;
    /** The most characters of a JCR path in a message. */
    static final int MAX_PATH_LENGTH = 1024;

    private static final char SEPARATOR = ':';
    private static final Pattern BASE64_URL = Pattern.compile("[A-Za-z0-9_-]*");
    /** A whole number as {@link Long#toString(long)} writes it. The longest {@code long} has 19 digits. */
    private static final Pattern WHOLE_NUMBER = Pattern.compile("-?\\d{1,19}");

    private final Type type;
    private final Map<Field, String> values;

    private ClusterMessage(Type type, Map<Field, String> values) {
        this.type = type;
        this.values = values;
    }

    /** What a message asks for, with the fields of its text, in their order. */
    public enum Type {
        /** The node that the message names ended this session. Every node refuses it and drops it. */
        END_SESSION(ClusterChannel.END_SESSION, Field.REF, Field.CREATION_TIME, Field.MAX_INACTIVE_SECONDS,
                Field.NODE),
        /** The node that holds this session ends it. The node that the message names posts the result. */
        REQUEST_END_SESSION(ClusterChannel.REQUEST_END_SESSION, Field.REF, Field.CREATION_TIME,
                Field.MAX_INACTIVE_SECONDS, Field.NODE, Field.ACTOR, Field.ACTOR_PATH),
        /** Every node ends the sessions of this user that it holds when it gets the message. */
        END_USER_SESSIONS(ClusterChannel.END_USER_SESSIONS, Field.USER_KEY, Field.NODE, Field.ACTOR,
                Field.ACTOR_PATH);

        private final String prefix;
        private final List<Field> fields;

        Type(String prefix, Field... fields) {
            this.prefix = prefix;
            this.fields = List.of(fields);
        }
    }

    /** One field of a message, with the rule that its value must follow. */
    private enum Field {
        REF(SessionRefs::isRef),
        /** Any {@code long}: the encoder writes the creation time that the servlet container gives. */
        CREATION_TIME(value -> wholeNumber(value).isPresent()),
        /** Any {@code int}: a session can have any timeout, and zero or less means no timeout. */
        MAX_INACTIVE_SECONDS(value -> wholeNumber(value).stream()
                .anyMatch(number -> number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE)),
        NODE(value -> value.length() <= MAX_NAME_LENGTH),
        ACTOR(value -> value.length() <= MAX_NAME_LENGTH),
        ACTOR_PATH(value -> value.length() <= MAX_PATH_LENGTH),
        USER_KEY(value -> value.startsWith("/") && value.length() <= MAX_PATH_LENGTH);

        private final Predicate<String> rule;

        Field(Predicate<String> rule) {
            this.rule = rule;
        }
    }

    /**
     * The message of a node that ended a session.
     *
     * @param originNode the node that sends the message
     */
    public static String endSession(SessionRecord session, String originNode) {
        return encode(Type.END_SESSION, session.getRef(), Long.toString(session.getCreationTime()),
                Integer.toString(session.getMaxInactiveSeconds()), limit(originNode, MAX_NAME_LENGTH));
    }

    /** The message of a node that asks the node of a session to end it. */
    public static String requestEndSession(SessionRecord session, Actor actor) {
        return encode(Type.REQUEST_END_SESSION, session.getRef(), Long.toString(session.getCreationTime()),
                Integer.toString(session.getMaxInactiveSeconds()), limit(session.getNode(), MAX_NAME_LENGTH),
                limit(actor.name(), MAX_NAME_LENGTH), limit(actor.path(), MAX_PATH_LENGTH));
    }

    /**
     * The message of a node that ends all the sessions of a user.
     *
     * @param originNode the node that sends the message
     */
    public static String endUserSessions(String userKey, String originNode, Actor actor) {
        return encode(Type.END_USER_SESSIONS, userKey, limit(originNode, MAX_NAME_LENGTH),
                limit(actor.name(), MAX_NAME_LENGTH), limit(actor.path(), MAX_PATH_LENGTH));
    }

    /**
     * @return the message, or nothing when the text is not a valid message
     */
    public static Optional<ClusterMessage> decode(String text) {
        if (text == null || text.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        for (Type type : Type.values()) {
            if (text.startsWith(type.prefix)) {
                return decode(type, text.substring(type.prefix.length()));
            }
        }
        return Optional.empty();
    }

    public Type type() {
        return type;
    }

    public String ref() {
        return values.get(Field.REF);
    }

    public long creationTime() {
        return Long.parseLong(values.get(Field.CREATION_TIME));
    }

    public int maxInactiveSeconds() {
        return Integer.parseInt(values.get(Field.MAX_INACTIVE_SECONDS));
    }

    /**
     * The node that a request names for the session, which posts the result. For the two other
     * types, the node that sent the message.
     */
    public String node() {
        return values.get(Field.NODE);
    }

    public String userKey() {
        return values.get(Field.USER_KEY);
    }

    /** The administrator that the message names. */
    public Actor actor() {
        return Actor.relayed(values.get(Field.ACTOR), values.get(Field.ACTOR_PATH));
    }

    private static String encode(Type type, String... fields) {
        StringBuilder text = new StringBuilder(type.prefix);
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                text.append(SEPARATOR);
            }
            text.append(Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(fields[i].getBytes(StandardCharsets.UTF_8)));
        }
        return text.toString();
    }

    private static Optional<ClusterMessage> decode(Type type, String body) {
        String[] parts = body.split(String.valueOf(SEPARATOR), -1);
        if (parts.length != type.fields.size()) {
            return Optional.empty();
        }
        Map<Field, String> values = new EnumMap<>(Field.class);
        for (int i = 0; i < parts.length; i++) {
            Field field = type.fields.get(i);
            Optional<String> value = decodeField(parts[i]).filter(field.rule);
            if (value.isEmpty()) {
                return Optional.empty();
            }
            values.put(field, value.get());
        }
        return Optional.of(new ClusterMessage(type, values));
    }

    private static Optional<String> decodeField(String encoded) {
        if (!BASE64_URL.matcher(encoded).matches()) {
            return Optional.empty();
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(encoded);
            return Optional.of(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString());
        } catch (IllegalArgumentException | CharacterCodingException e) {
            // Not a field of this module. The caller logs that it ignores the message, without its text.
            return Optional.empty();
        }
    }

    /**
     * @return the number, or nothing when the text is not a whole number in the range of a {@code long}
     */
    private static OptionalLong wholeNumber(String value) {
        if (!WHOLE_NUMBER.matcher(value).matches()) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(value));
        } catch (NumberFormatException e) {
            // 19 digits can be more than the largest long: the message is not valid.
            return OptionalLong.empty();
        }
    }

    private static String limit(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
