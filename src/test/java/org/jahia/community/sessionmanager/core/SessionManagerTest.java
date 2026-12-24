package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannel;
import org.jahia.community.sessionmanager.cluster.ClusterMessage;
import org.jahia.community.sessionmanager.cluster.LocalOnlyChannel;
import org.jahia.community.sessionmanager.core.TerminationResult.Status;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.servlet.http.HttpSession;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SessionManagerTest {

    private static final Actor ADMIN = Fixtures.ROOT_ACTOR;
    private static final long NOW = 1_800_000_000_000L;
    /** The creation time of the session of the tests. */
    private static final long CREATED = NOW - 5_000L;

    private final LocalSessionRegistry registry = new LocalSessionRegistry("node-a");
    private final SessionEnder ender = mock(SessionEnder.class);
    private final UserSessionInvalidator invalidator = mock(UserSessionInvalidator.class);
    private final AuditPublisher audit = mock(AuditPublisher.class);
    private final FakeCluster cluster = new FakeCluster();
    private final HttpSession session = Fixtures.session("id-1", NOW - 5_000L, 1800);
    private long now = NOW;
    private ClusterChannel channel = cluster;
    private SessionManager manager;

    @Before
    public void setUp() {
        manager = new SessionManager(registry, ender, () -> channel, invalidator, audit, () -> now, "node-a");
        when(ender.end(any())).thenReturn(true);
        when(invalidator.lookup(Fixtures.ALICE_KEY)).thenReturn(Fixtures.ALICE);
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(true);
    }

    private ClusterMessage sentMessage() {
        assertThat(cluster.messages).hasSize(1);
        return ClusterMessage.decode(cluster.messages.get(0)).orElseThrow();
    }

    private Map<String, String> postedEvent(String type) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> event = ArgumentCaptor.forClass(Map.class);
        verify(audit).post(eq(type), event.capture());
        return event.getValue();
    }

    @Test
    public void publishesANewSessionToTheClusterAtOnce() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(cluster.shared).containsOnlyKeys(SessionRefs.refOf("id-1"));
    }

    @Test
    public void publishesAnActiveSessionAgainOnlyAfterOneMinute() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.shared.clear();

        now += SessionManager.PUBLISH_INTERVAL_MS - 1;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(cluster.shared).isEmpty();

        now += 1;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(cluster.shared).hasSize(1);
    }

    @Test
    public void listsTheSessionsOfThisNodeOnAStandaloneServer() {
        channel = new LocalOnlyChannel();
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.listSessions()).extracting(SessionRecord::getUsername).containsExactly("alice");
        assertThat(manager.isClusterWide()).isFalse();
    }

    @Test
    public void listsTheSessionsOfEveryNodeTheMostRecentlyUsedFirst() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.publish(Fixtures.newRecord("remote-old", Fixtures.BOB, "node-b", NOW - 60_000L));
        cluster.publish(Fixtures.newRecord("remote-new", Fixtures.BOB, "node-b", NOW + 1_000L));

        assertThat(manager.listSessions()).extracting(SessionRecord::getRef).containsExactly(
                SessionRefs.refOf("remote-new"), SessionRefs.refOf("id-1"), SessionRefs.refOf("remote-old"));
    }

    @Test
    public void prefersItsOwnRecordToTheSharedOneForTheSameSession() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        now += 30_000L;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.listSessions()).singleElement()
                .satisfies(sessionRecord -> assertThat(sessionRecord.getLastAccessTime()).isEqualTo(NOW + 30_000L));
    }

    @Test
    public void leavesOutASharedSessionThatPassedItsTimeout() {
        cluster.publish(Fixtures.newRecord("stale", Fixtures.BOB, "node-b", NOW - 1_800_001L));

        assertThat(manager.listSessions()).isEmpty();
    }

    @Test
    public void removesASessionFromBothListsWhenTheContainerEndsIt() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        manager.sessionEnded("id-1");
        manager.sessionEnded("never-tracked");

        assertThat(manager.listSessions()).isEmpty();
        assertThat(cluster.shared).isEmpty();
    }

    @Test
    public void endsASessionOfThisNodeAndReportsIt() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        String ref = SessionRefs.refOf("id-1");

        TerminationResult result = manager.terminateSession(ref, ADMIN);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(result.count()).isEqualTo(1);
        assertThat(manager.listSessions()).isEmpty();
        assertThat(sentMessage().type()).isEqualTo(ClusterMessage.Type.END_SESSION);
        assertThat(sentMessage().ref()).isEqualTo(ref);
        assertThat(sentMessage().creationTime()).isEqualTo(CREATED);
        assertThat(sentMessage().maxInactiveSeconds()).isEqualTo(1800);
        assertThat(sentMessage().node()).isEqualTo("node-a");
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("actor", "root").containsEntry("actorPath", "/users/root")
                .containsEntry("target", "alice").doesNotContainKey("relayed")
                .containsEntry("sourceIp", "203.0.113.5").containsEntry("outcome", "success")
                .containsEntry("sessionRef", ref).containsEntry("node", "node-a").containsEntry("reason", "admin")
                .containsEntry("timestamp", "2027-01-15T08:00:00Z");
        assertThat(event.values()).doesNotContain("id-1");
    }

    @Test
    public void refusesASessionThatAnAdministratorEndedForOneDay() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(manager.isRevoked("id-1", CREATED)).isFalse();

        manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        assertThat(manager.isRevoked("id-2", CREATED)).isFalse();
        assertThat(manager.isRevoked(null, CREATED)).isFalse();
        now += RevokedSessions.MIN_RETENTION_MS;
        assertThat(manager.isRevoked("id-1", CREATED)).isFalse();
    }

    @Test
    public void acceptsANewSessionThatAStoreGaveTheIdOfAnEndedSession() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(manager.isRevoked("id-1", NOW + 1)).isFalse();
    }

    @Test
    public void doesNotListAgainASessionThatARunningRequestRecordsAfterItsEnd() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.listSessions()).isEmpty();
    }

    @Test
    public void refusesASessionThatTheServerCouldNotRemove() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        when(ender.end(any())).thenReturn(false);

        manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED).get("detail")).contains("refuses it");
    }

    @Test
    public void refusesASessionThatAnotherNodeEndedEvenBeforeItRecordedIt() {
        SessionRecord ended = Fixtures.newRecord("not-seen-yet", Fixtures.BOB, "node-b", NOW);

        manager.onClusterMessage(ClusterMessage.endSession(ended, "node-b"));

        assertThat(manager.isRevoked("not-seen-yet", ended.getCreationTime())).isTrue();
    }

    @Test
    public void refusesASessionOfAnotherNodeAsSoonAsItAsksTheCluster() {
        cluster.publish(Fixtures.newRecord("remote", Fixtures.BOB, "node-b", NOW));

        manager.terminateSession(SessionRefs.refOf("remote"), ADMIN);

        assertThat(manager.isRevoked("remote", Fixtures.RECORD_CREATED)).isTrue();
    }

    @Test
    public void holdsTheSessionObjectOnlyWithoutASharedStore() {
        when(ender.isDistributed()).thenReturn(true);
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(registry.findByRef(SessionRefs.refOf("id-1")).get().getSession()).isNull();

        when(ender.isDistributed()).thenReturn(false);
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);
        assertThat(registry.findByRef(SessionRefs.refOf("id-2")).get().getSession()).isNotNull();
    }

    @Test
    public void keepsASessionThatTheServerCouldNotEnd() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        when(ender.end(any())).thenReturn(false);

        TerminationResult result = manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(manager.listSessions()).hasSize(1);
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure");
    }

    @Test
    public void asksTheClusterToEndASessionOfAnotherNode() {
        cluster.publish(Fixtures.newRecord("remote", Fixtures.BOB, "node-b", NOW));
        String ref = SessionRefs.refOf("remote");

        TerminationResult result = manager.terminateSession(ref, ADMIN);

        assertThat(result.status()).isEqualTo(Status.REQUESTED);
        assertThat(sentMessage().type()).isEqualTo(ClusterMessage.Type.REQUEST_END_SESSION);
        assertThat(sentMessage().ref()).isEqualTo(ref);
        assertThat(sentMessage().node()).isEqualTo("node-b");
        assertThat(sentMessage().actor().name()).isEqualTo("root");
        assertThat(sentMessage().actor().path()).isEqualTo("/users/root");
        verify(ender, never()).end(any());
    }

    @Test
    public void postsARequestedOutcomeAndNotASuccessForASessionOfAnotherNode() {
        cluster.publish(Fixtures.newRecord("remote", Fixtures.BOB, "node-b", NOW));

        manager.terminateSession(SessionRefs.refOf("remote"), ADMIN);

        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("target", "bob").containsEntry("outcome", "requested")
                .containsEntry("actorPath", "/users/root");
        assertThat(event.get("detail")).contains("request sent to node node-b");
    }

    @Test
    public void reportsAnUnknownSessionWithAnEvent() {
        String ref = SessionRefs.refOf("unknown");

        TerminationResult result = manager.terminateSession(ref, ADMIN);

        assertThat(result.status()).isEqualTo(Status.NOT_FOUND);
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure")
                .containsEntry("sessionRef", ref).containsEntry("actor", "root");
    }

    @Test
    public void reportsAFailureWhenTheRequestCannotReachTheCluster() {
        cluster.publish(Fixtures.newRecord("remote", Fixtures.BOB, "node-b", NOW));
        cluster.deaf = true;

        TerminationResult result = manager.terminateSession(SessionRefs.refOf("remote"), ADMIN);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure");
    }

    @Test
    public void endsItsOwnSessionAndPostsTheEventDuringAClusterFault() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.broken = true;

        TerminationResult result = manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("outcome", "success");
        assertThat(event.get("detail")).contains("could not be told");
    }

    @Test
    public void endsEverySessionOfAUserDuringAClusterFault() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.recordRequest(Fixtures.session("id-2", CREATED, 1800), Fixtures.ALICE, Fixtures.CLIENT);
        cluster.broken = true;

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        assertThat(postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED).get("detail")).contains("could not be told");
    }

    @Test
    public void aClusterFaultNeverBreaksARequestOrTheEndOfASession() {
        cluster.broken = true;

        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(manager.listSessions()).hasSize(1);
        manager.sessionEnded("id-1");

        assertThat(registry.size()).isZero();
    }

    @Test
    public void triesAFailedPublicationAgainOnlyAfterOneMinute() {
        cluster.broken = true;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.broken = false;

        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(cluster.shared).isEmpty();

        now += SessionManager.PUBLISH_INTERVAL_MS;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(cluster.shared).hasSize(1);
    }

    @Test
    public void showsTheNewestRecordOfASessionThatTwoNodesServed() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.shared.put(SessionRefs.refOf("id-1"),
                Fixtures.newRecord("id-1", Fixtures.ALICE, "node-b", NOW + 30_000L));

        assertThat(manager.listSessions()).singleElement().extracting(SessionRecord::getNode).isEqualTo("node-b");
    }

    @Test
    public void refusesAValueThatIsNotASessionReference() {
        assertThatThrownBy(() -> manager.terminateSession("id-1", ADMIN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void endsAllTheSessionsOfAUserOnEveryNode() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);
        cluster.publish(Fixtures.newRecord("remote", Fixtures.ALICE, "node-b", NOW));

        Actor elevated = new Actor("jdoe", "/users/jd/oe/jdoe", "root", "203.0.113.5", false);
        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, elevated);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(result.count()).isEqualTo(2);
        verify(invalidator).invalidateSessionsBefore(Fixtures.ALICE_KEY, NOW);
        assertThat(sentMessage().type()).isEqualTo(ClusterMessage.Type.END_USER_SESSIONS);
        assertThat(sentMessage().userKey()).isEqualTo(Fixtures.ALICE_KEY);
        assertThat(sentMessage().node()).isEqualTo("node-a");
        assertThat(sentMessage().actor().name()).isEqualTo("jdoe");
        assertThat(sentMessage().actor().path()).isEqualTo("/users/jd/oe/jdoe");
        assertThat(manager.isRevoked("remote", Fixtures.RECORD_CREATED)).isTrue();
        assertThat(registry.findByUser(Fixtures.ALICE_KEY)).isEmpty();
        assertThat(registry.size()).isEqualTo(1);
        assertThat(postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED)).containsEntry("actor", "jdoe")
                .containsEntry("actorPath", "/users/jd/oe/jdoe").containsEntry("effectiveUser", "root").containsEntry("target", "alice").containsEntry("count", "2")
                .containsEntry("outcome", "success").doesNotContainKey("sessionRef");
    }

    @Test
    public void makesJahiaRefuseTheSessionsOfAUserThatItCannotSee() {
        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(result.count()).isZero();
        verify(invalidator).invalidateSessionsBefore(Fixtures.ALICE_KEY, NOW);
    }

    @Test
    public void reportsAPartialResultWhenTheUserNodeCannotBeChanged() {
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.PARTIAL);
        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure");
        assertThat(event.get("detail")).contains("could not be changed");
    }

    @Test
    public void reportsAFailureWhenNothingCouldBeDoneForAUser() {
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);

        assertThat(manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN).status()).isEqualTo(Status.FAILED);
    }

    @Test
    public void reportsAnUnknownUser() {
        assertThat(manager.terminateUserSessions("/users/nobody", ADMIN).status()).isEqualTo(Status.NOT_FOUND);
        assertThat(manager.terminateUserSessions(null, ADMIN).status()).isEqualTo(Status.NOT_FOUND);
        verify(invalidator, never()).invalidateSessionsBefore(any(), anyLong());
        verify(audit, org.mockito.Mockito.times(2)).post(eq(AuditPublisher.USER_SESSIONS_TERMINATED), any());
    }

    @Test
    public void reportsAFailureWhenTheRepositoryFails() {
        when(invalidator.lookup("/users/broken")).thenThrow(new IllegalStateException("repository down"));
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong()))
                .thenThrow(new IllegalStateException("repository down"));
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.terminateUserSessions("/users/broken", ADMIN).status()).isEqualTo(Status.NOT_FOUND);
        assertThat(manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN).status()).isEqualTo(Status.PARTIAL);
    }

    @Test
    public void reportsAFailureWhenASessionOfAUserCannotBeRemoved() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        when(ender.end(any())).thenReturn(false);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(manager.isRevoked("id-1", CREATED)).isTrue();
        assertThat(postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED)).containsEntry("outcome", "failure");
    }

    @Test
    public void failsWhenNeitherTheUserNodeNorTheOtherNodesCouldBeReached() {
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        cluster.deaf = true;

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure");
        assertThat(event.get("detail")).contains("could not be changed").contains("could not be told");
    }

    @Test
    public void reportsAPartialResultOnAStandaloneServerWhenTheUserNodeCannotBeChanged() {
        channel = new LocalOnlyChannel();
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN).status()).isEqualTo(Status.PARTIAL);
    }

    @Test
    public void endsASessionOfAUserWhateverItsCreationTime() {
        // The clock of the node that created the session can be ahead of the clock of this node.
        manager.recordRequest(Fixtures.session("id-ahead", NOW + 3_600_000L, 1800), Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.status()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        assertThat(manager.isRevoked("id-ahead", NOW + 3_600_000L)).isTrue();
    }

    @Test
    public void tellsWhenTheSessionListIsFull() {
        LocalSessionRegistry small = new LocalSessionRegistry("node-a", 1);
        SessionManager limited = new SessionManager(small, ender, () -> channel, invalidator, audit, () -> now,
                "node-a");
        assertThat(limited.isTruncated()).isFalse();

        limited.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        limited.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);
        limited.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(limited.isTruncated()).isTrue();
        assertThat(limited.listSessions()).extracting(SessionRecord::getUsername).containsExactly("alice");
        limited.sessionEnded("id-1");
        assertThat(limited.isTruncated()).isFalse();
    }

    @Test
    public void exposesTheNodeAndTheStorageMode() {
        when(ender.isDistributed()).thenReturn(true);

        assertThat(manager.getNode()).isEqualTo("node-a");
        assertThat(manager.isDistributed()).isTrue();
        assertThat(manager.isClusterWide()).isTrue();
        assertThat(manager.isTruncated()).isFalse();
    }
}
