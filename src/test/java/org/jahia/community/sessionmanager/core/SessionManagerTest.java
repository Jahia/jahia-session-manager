package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannel;
import org.jahia.community.sessionmanager.cluster.LocalOnlyChannel;
import org.jahia.community.sessionmanager.core.TerminationResult.Status;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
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

    private static final Actor ADMIN = new Actor("root", null, "203.0.113.5");
    private static final long NOW = 1_800_000_000_000L;

    /** A cluster channel in memory, which records what the manager sends. */
    private static final class FakeCluster implements ClusterChannel {
        final Map<String, SessionRecord> shared = new LinkedHashMap<>();
        final List<String> messages = new ArrayList<>();

        @Override
        public boolean isClusterWide() {
            return true;
        }

        @Override
        public void publish(SessionRecord record) {
            shared.put(record.getRef(), record);
        }

        @Override
        public void retract(String ref) {
            shared.remove(ref);
        }

        @Override
        public Collection<SessionRecord> records() {
            return new ArrayList<>(shared.values());
        }

        @Override
        public void broadcast(String message) {
            messages.add(message);
        }

        @Override
        public void close() {
            // Nothing to release.
        }
    }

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
        cluster.publish(Fixtures.record("remote-old", Fixtures.BOB, "node-b", NOW - 60_000L));
        cluster.publish(Fixtures.record("remote-new", Fixtures.BOB, "node-b", NOW + 1_000L));

        assertThat(manager.listSessions()).extracting(SessionRecord::getRef).containsExactly(
                SessionRefs.refOf("remote-new"), SessionRefs.refOf("id-1"), SessionRefs.refOf("remote-old"));
    }

    @Test
    public void prefersItsOwnRecordToTheSharedOneForTheSameSession() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        now += 30_000L;
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        assertThat(manager.listSessions()).singleElement()
                .satisfies(record -> assertThat(record.getLastAccessTime()).isEqualTo(NOW + 30_000L));
    }

    @Test
    public void leavesOutASharedSessionThatPassedItsTimeout() {
        cluster.publish(Fixtures.record("stale", Fixtures.BOB, "node-b", NOW - 1_800_001L));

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

        assertThat(result.getStatus()).isEqualTo(Status.TERMINATED);
        assertThat(result.getCount()).isEqualTo(1);
        assertThat(manager.listSessions()).isEmpty();
        assertThat(cluster.messages).containsExactly(ClusterChannel.END_SESSION + ref);
        Map<String, String> event = postedEvent(AuditPublisher.SESSION_TERMINATED);
        assertThat(event).containsEntry("actor", "root").containsEntry("target", "alice")
                .containsEntry("sourceIp", "203.0.113.5").containsEntry("outcome", "success")
                .containsEntry("sessionRef", ref).containsEntry("node", "node-a").containsEntry("reason", "admin")
                .containsEntry("timestamp", "2027-01-15T08:00:00Z");
        assertThat(event.values()).doesNotContain("id-1");
    }

    @Test
    public void refusesASessionThatAnAdministratorEndedForOneDay() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        assertThat(manager.isRevoked("id-1")).isFalse();

        manager.terminateSession(SessionRefs.refOf("id-1"), ADMIN);

        assertThat(manager.isRevoked("id-1")).isTrue();
        assertThat(manager.isRevoked("id-2")).isFalse();
        assertThat(manager.isRevoked(null)).isFalse();
        now += SessionManager.REVOKED_RETENTION_MS;
        assertThat(manager.isRevoked("id-1")).isFalse();
    }

    @Test
    public void refusesASessionThatAnotherNodeEndedEvenBeforeItRecordedIt() {
        manager.onClusterMessage(ClusterChannel.END_SESSION + SessionRefs.refOf("not-seen-yet"));

        assertThat(manager.isRevoked("not-seen-yet")).isTrue();
    }

    @Test
    public void refusesASessionOfAnotherNodeAsSoonAsItAsksTheCluster() {
        cluster.publish(Fixtures.record("remote", Fixtures.BOB, "node-b", NOW));

        manager.terminateSession(SessionRefs.refOf("remote"), ADMIN);

        assertThat(manager.isRevoked("remote")).isTrue();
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

        assertThat(result.getStatus()).isEqualTo(Status.FAILED);
        assertThat(manager.listSessions()).hasSize(1);
        assertThat(manager.isRevoked("id-1")).isFalse();
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("outcome", "failure");
    }

    @Test
    public void asksTheClusterToEndASessionOfAnotherNode() {
        cluster.publish(Fixtures.record("remote", Fixtures.BOB, "node-b", NOW));
        String ref = SessionRefs.refOf("remote");

        TerminationResult result = manager.terminateSession(ref, ADMIN);

        assertThat(result.getStatus()).isEqualTo(Status.REQUESTED);
        assertThat(cluster.messages).containsExactly(ClusterChannel.END_SESSION + ref);
        verify(ender, never()).end(any());
        assertThat(postedEvent(AuditPublisher.SESSION_TERMINATED)).containsEntry("target", "bob")
                .containsEntry("detail", "requested on node node-b");
    }

    @Test
    public void reportsAnUnknownSessionWithoutAnEvent() {
        TerminationResult result = manager.terminateSession(SessionRefs.refOf("unknown"), ADMIN);

        assertThat(result.getStatus()).isEqualTo(Status.NOT_FOUND);
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void refusesAValueThatIsNotASessionReference() {
        assertThatThrownBy(() -> manager.terminateSession("id-1", ADMIN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void endsAllTheSessionsOfAUserOnEveryNode() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);
        cluster.publish(Fixtures.record("remote", Fixtures.ALICE, "node-b", NOW));

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, new Actor("jdoe", "root", "203.0.113.5"));

        assertThat(result.getStatus()).isEqualTo(Status.TERMINATED);
        assertThat(result.getCount()).isEqualTo(2);
        verify(invalidator).invalidateSessionsBefore(Fixtures.ALICE_KEY, NOW);
        assertThat(cluster.messages).containsExactly(ClusterChannel.END_USER_SESSIONS + Fixtures.ALICE_KEY);
        assertThat(registry.findByUser(Fixtures.ALICE_KEY)).isEmpty();
        assertThat(registry.size()).isEqualTo(1);
        assertThat(postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED)).containsEntry("actor", "jdoe")
                .containsEntry("effectiveUser", "root").containsEntry("target", "alice").containsEntry("count", "2")
                .containsEntry("outcome", "success").doesNotContainKey("sessionRef");
    }

    @Test
    public void makesJahiaRefuseTheSessionsOfAUserThatItCannotSee() {
        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        assertThat(result.getStatus()).isEqualTo(Status.TERMINATED);
        assertThat(result.getCount()).isZero();
        verify(invalidator).invalidateSessionsBefore(Fixtures.ALICE_KEY, NOW);
    }

    @Test
    public void reportsAFailureWhenTheUserNodeCannotBeChanged() {
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        TerminationResult result = manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN);

        // The known session is ended, but the event says that the result is partial.
        assertThat(result.getStatus()).isEqualTo(Status.TERMINATED);
        assertThat(registry.size()).isZero();
        Map<String, String> event = postedEvent(AuditPublisher.USER_SESSIONS_TERMINATED);
        assertThat(event).containsEntry("outcome", "failure");
        assertThat(event.get("detail")).contains("could not be changed");
    }

    @Test
    public void reportsAFailureWhenNothingCouldBeDoneForAUser() {
        when(invalidator.invalidateSessionsBefore(eq(Fixtures.ALICE_KEY), anyLong())).thenReturn(false);

        assertThat(manager.terminateUserSessions(Fixtures.ALICE_KEY, ADMIN).getStatus()).isEqualTo(Status.FAILED);
    }

    @Test
    public void reportsAnUnknownUser() {
        assertThat(manager.terminateUserSessions("/users/nobody", ADMIN).getStatus()).isEqualTo(Status.NOT_FOUND);
        assertThat(manager.terminateUserSessions(null, ADMIN).getStatus()).isEqualTo(Status.NOT_FOUND);
        verify(invalidator, never()).invalidateSessionsBefore(any(), anyLong());
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void endsItsSessionWhenAnotherNodeAsks() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        manager.onClusterMessage(ClusterChannel.END_SESSION + SessionRefs.refOf("id-1"));

        assertThat(registry.size()).isZero();
        assertThat(cluster.shared).isEmpty();
        // The node that received the request of the administrator posts the event, not this one.
        verify(audit, never()).post(any(), any());
    }

    @Test
    public void endsTheSessionsOfAUserWhenAnotherNodeAsks() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);
        manager.recordRequest(Fixtures.session("id-2", NOW, 1800), Fixtures.BOB, Fixtures.CLIENT);

        manager.onClusterMessage(ClusterChannel.END_USER_SESSIONS + Fixtures.ALICE_KEY);

        assertThat(manager.listSessions()).extracting(SessionRecord::getUsername).containsExactly("bob");
    }

    @Test
    public void ignoresAClusterMessageThatItDoesNotKnow() {
        manager.recordRequest(session, Fixtures.ALICE, Fixtures.CLIENT);

        manager.onClusterMessage(null);
        manager.onClusterMessage("X:anything");
        manager.onClusterMessage(ClusterChannel.END_SESSION + "not-a-ref");

        assertThat(registry.size()).isEqualTo(1);
        verify(ender, never()).end(any());
    }

    @Test
    public void exposesTheNodeAndTheStorageMode() {
        when(ender.isDistributed()).thenReturn(true);

        assertThat(manager.getNode()).isEqualTo("node-a");
        assertThat(manager.isDistributed()).isTrue();
        assertThat(manager.isClusterWide()).isTrue();
    }
}
