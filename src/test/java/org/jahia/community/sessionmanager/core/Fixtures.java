package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.audit.Actor;

import javax.servlet.http.HttpSession;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Test data shared by the tests of this package and of the others. */
public final class Fixtures {

    public static final String ALICE_KEY = "/users/ab/cd/alice";
    public static final UserIdentity ALICE = new UserIdentity(ALICE_KEY, "alice");
    public static final UserIdentity BOB = new UserIdentity("/users/ef/gh/bob", "bob");
    public static final String ROOT_KEY = "/users/root";
    public static final UserIdentity ROOT = new UserIdentity(ROOT_KEY, "root");
    /** The {@code root} user, from the address of an administrator. */
    public static final Actor ROOT_ACTOR = new Actor("root", ROOT_KEY, null, "203.0.113.5", true);
    /** An administrator who has the role of the module and is not {@code root}. */
    public static final Actor DELEGATED_ACTOR = new Actor("jdoe", "/users/jd/oe/jdoe", null, "203.0.113.9",
            false);
    public static final ClientInfo CLIENT = new ClientInfo("192.0.2.10", "Mozilla/5.0 (X11; Linux x86_64) Firefox/130.0");

    /** The creation time of the sessions that {@link #newRecord} gives. */
    public static final long RECORD_CREATED = 1_000L;

    private Fixtures() {
    }

    public static HttpSession session(String id, long creationTime, int maxInactiveSeconds) {
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn(id);
        when(session.getCreationTime()).thenReturn(creationTime);
        when(session.getMaxInactiveInterval()).thenReturn(maxInactiveSeconds);
        return session;
    }

    public static SessionRecord newRecord(String sessionId, UserIdentity user, String node, long lastAccess) {
        return SessionRecord.builder().ref(SessionRefs.refOf(sessionId)).userKey(user.userKey())
                .username(user.username()).creationTime(RECORD_CREATED).lastAccessTime(lastAccess).maxInactiveSeconds(1800)
                .sourceIp("192.0.2.10").userAgent("agent").node(node).build();
    }
}
