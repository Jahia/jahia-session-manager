package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.core.SessionManager.Action;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** The events of the requests that the module or the platform refuses before the module looks for a target. */
public class SessionManagerRefusalEventTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final Actor VISITOR = new Actor("guest", null, null, "198.51.100.7", false);
    private static final Actor EDITOR = new Actor("mathias", "/users/ma/th/mathias", null, "198.51.100.8", false);

    private final AuditPublisher audit = mock(AuditPublisher.class);
    private long now = NOW;
    private SessionManager manager;

    @Before
    public void setUp() {
        manager = new SessionManager(new LocalSessionRegistry("node-a"), mock(SessionEnder.class), FakeCluster::new,
                mock(UserSessionInvalidator.class), audit, () -> now, "node-a");
    }

    private List<Map<String, String>> postedEvents(String type, int count) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> event = ArgumentCaptor.forClass(Map.class);
        verify(audit, times(count)).post(eq(type), event.capture());
        return event.getAllValues();
    }

    @Test
    public void postsAFailureWithTheCauseForARequestWithAnInvalidValue() {
        manager.auditInvalidRequest(Action.END_SESSION, Fixtures.DELEGATED_ACTOR, "the session reference is not valid");

        Map<String, String> event = postedEvents(AuditPublisher.SESSION_TERMINATED, 1).get(0);
        assertThat(event).containsEntry(AuditPublisher.ACTOR, "jdoe")
                .containsEntry(AuditPublisher.SOURCE_IP, "203.0.113.9")
                .containsEntry(AuditPublisher.OUTCOME, "failure")
                .containsEntry(AuditPublisher.DETAIL, "the session reference is not valid")
                .containsEntry(AuditPublisher.NODE, "node-a")
                .doesNotContainKeys(AuditPublisher.SESSION_REF, AuditPublisher.PATH, AuditPublisher.TARGET);
    }

    @Test
    public void postsAFailureForACallerThatThePlatformRefusesWithTheTargetOfTheRequest() {
        String ref = SessionRefs.refOf("id-1");

        manager.auditDeniedRequest(Action.END_SESSION, EDITOR, ref);
        manager.auditDeniedRequest(Action.END_USER_SESSIONS, EDITOR, Fixtures.ALICE_KEY);

        assertThat(postedEvents(AuditPublisher.SESSION_TERMINATED, 1).get(0))
                .containsEntry(AuditPublisher.ACTOR, "mathias")
                .containsEntry(AuditPublisher.ACTOR_PATH, "/users/ma/th/mathias")
                .containsEntry(AuditPublisher.SOURCE_IP, "198.51.100.8")
                .containsEntry(AuditPublisher.SESSION_REF, ref)
                .containsEntry(AuditPublisher.OUTCOME, "failure")
                .containsEntry(AuditPublisher.DETAIL, "the platform refused the caller");
        assertThat(postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED, 1).get(0))
                .containsEntry(AuditPublisher.PATH, Fixtures.ALICE_KEY)
                .containsEntry(AuditPublisher.OUTCOME, "failure");
    }

    @Test
    public void leavesAValueWithoutAValidFormOutOfTheEvent() {
        manager.auditDeniedRequest(Action.END_SESSION, VISITOR, "JSESSIONID-value");
        manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, "alice");
        manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, "/a text that is not the path of a user");
        manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, null);

        assertThat(postedEvents(AuditPublisher.SESSION_TERMINATED, 1).get(0))
                .doesNotContainKeys(AuditPublisher.SESSION_REF, AuditPublisher.PATH);
        assertThat(postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED, 3))
                .allSatisfy(event -> assertThat(event).doesNotContainKeys(AuditPublisher.SESSION_REF, AuditPublisher.PATH));
    }

    @Test
    public void postsAFixedNumberOfRefusalsOfOneCallerInAMinuteAndSaysSoInTheLastOne() {
        for (int i = 0; i < SessionManager.REFUSALS_PER_CALLER + 3; i++) {
            manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, Fixtures.ALICE_KEY);
        }

        List<Map<String, String>> events = postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED,
                SessionManager.REFUSALS_PER_CALLER);
        assertThat(events.get(0).get(AuditPublisher.DETAIL)).isEqualTo("the platform refused the caller");
        assertThat(events.get(events.size() - 1).get(AuditPublisher.DETAIL))
                .startsWith("the platform refused the caller; ").contains("this caller");
    }

    @Test
    public void countsASignedInUserAsOneCallerFromEveryAddress() {
        for (int i = 0; i < SessionManager.REFUSALS_PER_CALLER + 3; i++) {
            manager.auditDeniedRequest(Action.END_USER_SESSIONS,
                    new Actor("mathias", "/users/ma/th/mathias", null, "198.51.100." + i, false), Fixtures.ALICE_KEY);
        }

        postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED, SessionManager.REFUSALS_PER_CALLER);
    }

    @Test
    public void theFirstRefusalOfTheNextMinuteGivesTheNumberOfRefusalsThatTheModuleDidNotPost() {
        for (int i = 0; i < SessionManager.REFUSALS_PER_CALLER + 3; i++) {
            manager.auditDeniedRequest(Action.END_USER_SESSIONS, EDITOR, Fixtures.ALICE_KEY);
        }
        now += SessionManager.REFUSAL_WINDOW_MS;

        manager.auditDeniedRequest(Action.END_USER_SESSIONS, EDITOR, Fixtures.ALICE_KEY);

        List<Map<String, String>> events = postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED,
                SessionManager.REFUSALS_PER_CALLER + 1);
        assertThat(events.get(events.size() - 1).get(AuditPublisher.DETAIL))
                .isEqualTo("the platform refused the caller; the module did not post 3 earlier refusals");
    }

    @Test
    public void postsTheRefusalsOfACallerAgainInTheNextMinute() {
        for (int i = 0; i < SessionManager.REFUSALS_PER_CALLER + 1; i++) {
            manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, Fixtures.ALICE_KEY);
        }
        now += SessionManager.REFUSAL_WINDOW_MS;

        manager.auditDeniedRequest(Action.END_USER_SESSIONS, VISITOR, Fixtures.ALICE_KEY);

        postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED, SessionManager.REFUSALS_PER_CALLER + 1);
    }

    @Test
    public void postsAFixedNumberOfRefusalsOfAllTheCallersWhoAreNotSignedInInAMinute() {
        for (int i = 0; i < SessionManager.REFUSALS_OF_GUESTS + 5; i++) {
            manager.auditDeniedRequest(Action.END_SESSION, new Actor("guest", null, null, "198.51.100." + i, false),
                    null);
        }

        List<Map<String, String>> events = postedEvents(AuditPublisher.SESSION_TERMINATED,
                SessionManager.REFUSALS_OF_GUESTS);
        assertThat(events.get(events.size() - 1).get(AuditPublisher.DETAIL)).contains("a caller who is not signed in");
    }

    @Test
    public void theCallersWhoAreNotSignedInDoNotUseTheEventsOfTheSignedInUsers() {
        for (int i = 0; i < SessionManager.REFUSALS_OF_GUESTS + 5; i++) {
            manager.auditDeniedRequest(Action.END_SESSION, new Actor("guest", null, null, "198.51.100." + i, false),
                    null);
            manager.auditDeniedRequest(Action.END_SESSION, new Actor(null, null, null, "203.0.113." + i, false), null);
        }

        manager.auditDeniedRequest(Action.END_USER_SESSIONS, EDITOR, Fixtures.ALICE_KEY);

        assertThat(postedEvents(AuditPublisher.USER_SESSIONS_TERMINATED, 1).get(0))
                .containsEntry(AuditPublisher.ACTOR, "mathias")
                .containsEntry(AuditPublisher.DETAIL, "the platform refused the caller");
    }

    @Test
    public void postsAFixedNumberOfRefusalsOfAllTheSignedInUsersInAMinute() {
        for (int i = 0; i < SessionManager.REFUSALS_OF_USERS + 5; i++) {
            manager.auditDeniedRequest(Action.END_SESSION,
                    new Actor("user" + i, "/users/us/er/user" + i, null, "198.51.100.7", false), null);
        }

        List<Map<String, String>> events = postedEvents(AuditPublisher.SESSION_TERMINATED,
                SessionManager.REFUSALS_OF_USERS);
        assertThat(events.get(events.size() - 1).get(AuditPublisher.DETAIL)).contains("a signed-in caller");
    }
}
