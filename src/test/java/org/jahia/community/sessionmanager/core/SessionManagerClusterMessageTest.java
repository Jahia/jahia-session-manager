package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannel;
import org.jahia.community.sessionmanager.cluster.ClusterMessage;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.servlet.http.HttpSession;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What a node does with a message of another cluster node. */
public class SessionManagerClusterMessageTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long CREATED = NOW - 5_000L;
    private static final String THIS_NODE = "node-a";
    private static final String OTHER_NODE = "node-b";
    /** An administrator whose name and path hold the separator of the message fields. */
    private static final Actor REMOTE_ADMIN = new Actor("jdoe:with:colons", "/users/jd/oe/jdoe:x", null, "203.0.113.5",
            false);

    private final LocalSessionRegistry registry = new LocalSessionRegistry(THIS_NODE);
    private final SessionEnder ender = mock(SessionEnder.class);
    private final UserSessionInvalidator invalidator = mock(UserSessionInvalidator.class);
    private final AuditPublisher audit = mock(AuditPublisher.class);
    private final FakeCluster cluster = new FakeCluster();
    private final HttpSession session = Fixtures.session("id-1", CREATED, 1800);
    private final String ref = SessionRefs.refOf("id-1");
    private SessionManager manager;

    @Before
    public void setUp() {
        manager = new SessionManager(registry, ender, () -> cluster, invalidator, audit, () -> NOW, THIS_NODE);
        when(ender.end(any())).thenReturn(true);
    }

    private SessionRecord trackedRecord() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        return registry.findByRef(ref).orElseThrow().getRecord();
    }

    private Map<String, String> postedEvent(String type) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> event = ArgumentCaptor.forClass(Map.class);
        verify(audit).post(eq(type), event.capture());
        return event.getValue();
    }

    @Test
    public void endsItsSessionAndPostsARelayedEventWhenAnotherNodeEndedIt() {
        SessionRecord held = trackedRecord();

        manager.onClusterMessage(ClusterMessage.endSession(held, OTHER_NODE));

        assertThat(registry.size()).isZero();
        assertThat(cluster.shared).isEmpty();
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        // The message names no administrator: the event of the other node has the name.
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("relayed", "true").containsEntry("target", "alice")
                .containsEntry("path", Fixtures.ALICE_KEY).containsEntry("sessionRef", ref)
                .containsEntry("outcome", "success").containsEntry("node", THIS_NODE)
                .doesNotContainKey("actor").doesNotContainKey("actorPath").doesNotContainKey("sourceIp");
        assertThat(event.get("detail")).contains(OTHER_NODE);
    }

    @Test
    public void postsARelayedFailureWhenItCannotEndASessionThatAnotherNodeEnded() {
        SessionRecord held = trackedRecord();
        when(ender.end(any())).thenReturn(false);

        manager.onClusterMessage(ClusterMessage.endSession(held, OTHER_NODE));

        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("relayed", "true").containsEntry("outcome", "failure")
                .containsEntry("sessionRef", ref);
        assertThat(event.get("detail")).contains(OTHER_NODE).contains("refuses it");
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
    }

    @Test
    public void postsNothingForTheEndOfASessionThatItDoesNotHold() {
        SessionRecord elsewhere = Fixtures.newRecord("elsewhere", Fixtures.BOB, OTHER_NODE, NOW);

        manager.onClusterMessage(ClusterMessage.endSession(elsewhere, OTHER_NODE));

        verify(audit, never()).post(any(), any());
        verify(ender, never()).end(any());
        assertThat(manager.isRevoked("elsewhere", elsewhere.getCreationTime())).isTrue();
    }

    @Test
    public void postsNoSecondEventForTheEndOfASessionThatItSentItself() {
        SessionRecord held = trackedRecord();

        manager.onClusterMessage(ClusterMessage.endSession(held, THIS_NODE));

        // The node already posted the event of the administrator when it sent the message.
        assertThat(registry.size()).isZero();
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void endsASessionAndPostsTheResultWhenAnotherNodeAsks() {
        SessionRecord held = trackedRecord();

        manager.onClusterMessage(ClusterMessage.requestEndSession(held, REMOTE_ADMIN));

        assertThat(registry.size()).isZero();
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("actor", "jdoe:with:colons").containsEntry("actorPath", "/users/jd/oe/jdoe:x")
                .containsEntry("relayed", "true").containsEntry("target", "alice").containsEntry("sessionRef", ref)
                .containsEntry("outcome", "success").containsEntry("node", THIS_NODE)
                .doesNotContainKey("sourceIp").doesNotContainKey("effectiveUser");
    }

    @Test
    public void postsAFailureWhenItCannotEndASessionThatAnotherNodeAsksFor() {
        SessionRecord held = trackedRecord();
        when(ender.end(any())).thenReturn(false);

        manager.onClusterMessage(ClusterMessage.requestEndSession(held, REMOTE_ADMIN));

        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("relayed", "true");
        assertThat(event.get("detail")).contains("refuses it");
    }

    @Test
    public void postsAFailureWhenItIsNamedForASessionThatItDoesNotHold() {
        SessionRecord lost = Fixtures.newRecord("lost", Fixtures.BOB, THIS_NODE, NOW);
        cluster.publish(lost);

        manager.onClusterMessage(ClusterMessage.requestEndSession(lost, REMOTE_ADMIN));

        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("relayed", "true")
                .containsEntry("actor", "jdoe:with:colons").containsEntry("sessionRef", lost.getRef())
                .containsEntry("target", "bob").containsEntry("path", Fixtures.BOB.userKey());
        assertThat(event.get("detail")).contains("does not hold the session").contains("refuses");
        assertThat(manager.isRevoked("lost", lost.getCreationTime())).isTrue();
        verify(ender, never()).end(any());
    }

    @Test
    public void postsTheFailureWithoutTheUserWhenTheSharedListDoesNotKnowTheSession() {
        SessionRecord lost = Fixtures.newRecord("lost", Fixtures.BOB, THIS_NODE, NOW);

        manager.onClusterMessage(ClusterMessage.requestEndSession(lost, REMOTE_ADMIN));

        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure")
                .containsEntry("sessionRef", lost.getRef()).doesNotContainKey("target").doesNotContainKey("path");
    }

    @Test
    public void postsNothingForARequestThatNamesAnotherNode() {
        SessionRecord elsewhere = Fixtures.newRecord("elsewhere", Fixtures.BOB, OTHER_NODE, NOW);

        manager.onClusterMessage(ClusterMessage.requestEndSession(elsewhere, REMOTE_ADMIN));

        verify(audit, never()).post(any(), any());
        assertThat(manager.isRevoked("elsewhere", elsewhere.getCreationTime())).isTrue();
    }

    @Test
    public void postsARelayedEventWhenItEndsASessionThatARequestNamesAnotherNodeFor() {
        trackedRecord();
        SessionRecord sameSessionOnOtherNode = Fixtures.newRecord("id-1", Fixtures.ALICE, OTHER_NODE, NOW);

        manager.onClusterMessage(ClusterMessage.requestEndSession(sameSessionOnOtherNode, REMOTE_ADMIN));

        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("relayed", "true").containsEntry("actor", "jdoe:with:colons")
                .containsEntry("actorPath", "/users/jd/oe/jdoe:x").containsEntry("target", "alice")
                .containsEntry("sessionRef", ref).containsEntry("outcome", "success").containsEntry("node", THIS_NODE);
        assertThat(event.get("detail")).contains(OTHER_NODE);
    }

    @Test
    public void postsARelayedEventWhenItEndsASessionThatARequestNamesAMissingNodeFor() {
        trackedRecord();
        SessionRecord sessionOfAMissingNode = Fixtures.newRecord("id-1", Fixtures.ALICE, "no-such-node", NOW);

        manager.onClusterMessage(ClusterMessage.requestEndSession(sessionOfAMissingNode, REMOTE_ADMIN));

        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("relayed", "true").containsEntry("actor", "jdoe:with:colons")
                .containsEntry("outcome", "success");
        assertThat(event.get("detail")).contains("no-such-node");
    }

    @Test
    public void postsAFailureEvenWhenAnotherNodeIsNamed() {
        trackedRecord();
        when(ender.end(any())).thenReturn(false);
        SessionRecord sameSessionOnOtherNode = Fixtures.newRecord("id-1", Fixtures.ALICE, OTHER_NODE, NOW);

        manager.onClusterMessage(ClusterMessage.requestEndSession(sameSessionOnOtherNode, REMOTE_ADMIN));

        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("relayed", "true");
        assertThat(event.get("detail")).contains("refuses it").contains(OTHER_NODE);
    }

    @Test
    public void endsTheSessionsOfAUserWhenAnotherNodeAsks() {
        trackedRecord();
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, OTHER_NODE, REMOTE_ADMIN));

        assertThat(manager.listSessions()).extracting(SessionRecord::getUsername).containsExactly("bob");
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("relayed", "true").containsEntry("actor", "jdoe:with:colons")
                .containsEntry("actorPath", "/users/jd/oe/jdoe:x").containsEntry("target", "alice")
                .containsEntry("path", Fixtures.ALICE_KEY).containsEntry("count", "1")
                .containsEntry("outcome", "success").containsEntry("node", THIS_NODE).doesNotContainKey("sourceIp");
        assertThat(event.get("detail")).contains(OTHER_NODE);
    }

    @Test
    public void postsNothingForTheSessionsOfAUserWhenItHoldsNone() {
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, OTHER_NODE, REMOTE_ADMIN));

        assertThat(registry.size()).isEqualTo(1);
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void postsNoSecondEventForItsOwnRequestToEndTheSessionsOfAUser() {
        trackedRecord();

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, THIS_NODE, REMOTE_ADMIN));

        // The node already posted the event of the administrator when it sent the message.
        assertThat(registry.size()).isZero();
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void endsASessionOfTheUserThatItsOwnClockDatesAfterTheRequest() {
        // The clock of this node is one hour ahead of the clock of the sender.
        long ahead = NOW + 3_600_000L;
        manager.recordRequest(Fixtures.session("id-ahead", ahead, 1800), Fixtures.ALICE, Fixtures.CLIENT);

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, OTHER_NODE, REMOTE_ADMIN));

        assertThat(registry.size()).isZero();
        assertThat(manager.isRevoked("id-ahead", ahead)).isTrue();
    }

    @Test
    public void postsAFailureWhenItCannotEndTheSessionsOfAUserThatAnotherNodeAsksFor() {
        trackedRecord();
        when(ender.end(any())).thenReturn(false);

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, OTHER_NODE, REMOTE_ADMIN));

        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure").containsEntry("relayed", "true")
                .containsEntry("actor", "jdoe:with:colons").containsEntry("actorPath", "/users/jd/oe/jdoe:x")
                .containsEntry("target", "alice").containsEntry("path", Fixtures.ALICE_KEY)
                .containsEntry("count", "1").containsEntry("node", THIS_NODE).doesNotContainKey("sourceIp");
        assertThat(event.get("detail")).contains("could not remove every session");
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
    }

    @Test
    public void postsNoSecondFailureForItsOwnRequestToEndTheSessionsOfAUser() {
        trackedRecord();
        when(ender.end(any())).thenReturn(false);

        manager.onClusterMessage(ClusterMessage.endUserSessions(Fixtures.ALICE_KEY, THIS_NODE, REMOTE_ADMIN));

        verify(audit, never()).post(any(), any());
    }

    @Test
    public void ignoresAMessageThatIsNotValid() {
        SessionRecord held = trackedRecord();
        String request = ClusterMessage.requestEndSession(held, REMOTE_ADMIN);

        manager.onClusterMessage(null);
        manager.onClusterMessage("X:anything");
        manager.onClusterMessage(ClusterChannel.END_SESSION + ref);
        manager.onClusterMessage(ClusterChannel.REQUEST_END_SESSION + ref + ":jdoe");
        manager.onClusterMessage(ClusterChannel.END_USER_SESSIONS + NOW + ":" + Fixtures.ALICE_KEY);
        manager.onClusterMessage(request.substring(0, request.lastIndexOf(':')));
        manager.onClusterMessage(request + ":AAAA");

        assertThat(registry.size()).isEqualTo(1);
        assertThat(manager.isRevoked("id-1", CREATED)).isFalse();
        verify(ender, never()).end(any());
        verify(audit, never()).post(any(), any());
    }
}
