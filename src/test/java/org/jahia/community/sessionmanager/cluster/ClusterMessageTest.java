package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionRecord;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

public class ClusterMessageTest {

    private static final SessionRecord SESSION = Fixtures.newRecord("id-1", Fixtures.ALICE, "node-b", 5_000L);
    private static final Actor ADMIN = new Actor("j:doe", "/users/jd/oe/j:doe", "root", "203.0.113.5", false);

    /** The text of a message with these fields, as a node of the cluster writes it. */
    private static String text(String prefix, String... fields) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return prefix + Arrays.stream(fields)
                .map(field -> encoder.encodeToString(field.getBytes(StandardCharsets.UTF_8)))
                .collect(Collectors.joining(":"));
    }

    private static ClusterMessage decoded(String text) {
        return ClusterMessage.decode(text).orElseThrow();
    }

    @Test
    public void carriesTheEndOfASessionWithItsCreationTimeAndItsTimeout() {
        ClusterMessage message = decoded(ClusterMessage.endSession(SESSION));

        assertThat(message.type()).isEqualTo(ClusterMessage.Type.END_SESSION);
        assertThat(message.ref()).isEqualTo(SESSION.getRef());
        assertThat(message.creationTime()).isEqualTo(Fixtures.RECORD_CREATED);
        assertThat(message.maxInactiveSeconds()).isEqualTo(1800);
    }

    @Test
    public void carriesARequestWithTheNodeAndTheAdministrator() {
        ClusterMessage message = decoded(ClusterMessage.requestEndSession(SESSION, ADMIN));

        assertThat(message.type()).isEqualTo(ClusterMessage.Type.REQUEST_END_SESSION);
        assertThat(message.ref()).isEqualTo(SESSION.getRef());
        assertThat(message.node()).isEqualTo("node-b");
        assertThat(message.actor().name()).isEqualTo("j:doe");
        assertThat(message.actor().path()).isEqualTo("/users/jd/oe/j:doe");
    }

    @Test
    public void carriesTheEndOfTheSessionsOfAUserWithTheSenderAndTheAdministrator() {
        ClusterMessage message = decoded(ClusterMessage.endUserSessions("/users/a:b/alice", "node-a", ADMIN));

        assertThat(message.type()).isEqualTo(ClusterMessage.Type.END_USER_SESSIONS);
        assertThat(message.userKey()).isEqualTo("/users/a:b/alice");
        assertThat(message.node()).isEqualTo("node-a");
        assertThat(message.actor().name()).isEqualTo("j:doe");
    }

    @Test
    public void givesTheAdministratorOfAMessageNoAddressAndNoRootRight() {
        Actor relayed = decoded(ClusterMessage.requestEndSession(SESSION, Fixtures.ROOT_ACTOR)).actor();

        assertThat(relayed.sourceIp()).isNull();
        assertThat(relayed.effectiveUser()).isNull();
        assertThat(relayed.isRoot()).isFalse();
    }

    @Test
    public void neverPutsAFieldInClearInTheText() {
        String text = ClusterMessage.requestEndSession(SESSION, ADMIN);

        assertThat(text).startsWith(ClusterChannel.REQUEST_END_SESSION).doesNotContain("j:doe")
                .doesNotContain(SESSION.getRef());
    }

    @Test
    public void acceptsAnAdministratorWithoutAPathAndASessionWithoutATimeout() {
        SessionRecord noTimeout = SESSION.seenAt(5_000L, "", "", -1);

        ClusterMessage message = decoded(ClusterMessage.requestEndSession(noTimeout, new Actor("jdoe", null, null,
                null, false)));

        assertThat(message.actor().path()).isEmpty();
        assertThat(message.maxInactiveSeconds()).isEqualTo(-1);
    }

    @Test
    public void shortensANameThatIsTooLongSoThatTheMessageStaysValid() {
        Actor longName = new Actor("n".repeat(2_000), "/" + "p".repeat(5_000), null, null, false);

        ClusterMessage message = decoded(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, "x".repeat(1_000),
                longName));

        assertThat(message.actor().name()).hasSize(ClusterMessage.MAX_NAME_LENGTH);
        assertThat(message.actor().path()).hasSize(ClusterMessage.MAX_PATH_LENGTH);
        assertThat(message.node()).hasSize(ClusterMessage.MAX_NAME_LENGTH);
    }

    @Test
    public void refusesATextThatIsNotAMessage() {
        assertThat(ClusterMessage.decode(null)).isEmpty();
        assertThat(ClusterMessage.decode("")).isEmpty();
        assertThat(ClusterMessage.decode("X:anything")).isEmpty();
        assertThat(ClusterMessage.decode(ClusterChannel.END_SESSION)).isEmpty();
    }

    @Test
    public void refusesAMessageWithTooFewOrTooManyFields() {
        String valid = ClusterMessage.endSession(SESSION);

        assertThat(ClusterMessage.decode(valid.substring(0, valid.lastIndexOf(':')))).isEmpty();
        assertThat(ClusterMessage.decode(valid + ":AAAA")).isEmpty();
    }

    @Test
    public void refusesAFieldThatIsNotInBase64() {
        assertThat(ClusterMessage.decode(ClusterChannel.END_SESSION + SESSION.getRef() + ":1000:1800")).isEmpty();
        assertThat(ClusterMessage.decode(ClusterChannel.END_USER_SESSIONS + "/users/alice:node:jdoe:path")).isEmpty();
        assertThat(ClusterMessage.decode(ClusterChannel.END_SESSION + "a=:b:c")).isEmpty();
        // One character alone is not a Base64 value.
        assertThat(ClusterMessage.decode(ClusterChannel.END_SESSION + "a:b:c")).isEmpty();
    }

    @Test
    public void refusesAFieldThatIsNotValidUtf8() {
        String broken = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[]{(byte) 0xC3, (byte) 0x28});

        assertThat(ClusterMessage.decode(ClusterChannel.END_USER_SESSIONS + broken + ":" + broken + ":" + broken
                + ":" + broken)).isEmpty();
    }

    @Test
    public void refusesAValueThatBreaksTheRuleOfItsField() {
        String ref = SESSION.getRef();

        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, "not-a-ref", "1000", "1800"))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, ref, "-1", "1800"))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, ref, "soon", "1800"))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, ref, "9".repeat(19), "1800"))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, ref, "1000", "long"))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_SESSION, ref, "1000", "9".repeat(10)))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_USER_SESSIONS, "alice", "node", "jdoe", "")))
                .isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_USER_SESSIONS, "/" + "u".repeat(1_024), "node",
                "jdoe", ""))).isEmpty();
        assertThat(ClusterMessage.decode(text(ClusterChannel.END_USER_SESSIONS, "/users/alice", "n".repeat(257),
                "jdoe", ""))).isEmpty();
    }

    @Test
    public void acceptsTheTextThatAnotherNodeWritesByHand() {
        ClusterMessage message = decoded(text(ClusterChannel.END_SESSION, SESSION.getRef(), "1000", "1800"));

        assertThat(message.creationTime()).isEqualTo(1_000L);
    }

    @Test
    public void refusesATextThatIsTooLong() {
        String tooLong = ClusterChannel.END_SESSION + "A".repeat(ClusterMessage.MAX_LENGTH);

        assertThat(ClusterMessage.decode(tooLong)).isEmpty();
    }
}
