package org.jahia.community.sessionmanager.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpSession;
import java.lang.reflect.InvocationTargetException;
import java.util.function.Supplier;

/**
 * Ends one session of this node.
 * <p>
 * Without a shared store, the registry holds the session object, and the module invalidates it. With
 * the distributed-sessions module, a session object is a wrapper that lives for one request only,
 * so the module asks the service of distributed-sessions to remove the session from the shared
 * store. The module calls that service by reflection, because its package exists only when
 * distributed-sessions is started.
 */
public class SessionEnder {

    static final String DISTRIBUTED_SESSIONS_SERVICE = "org.jahia.modules.session.api.DistributedSessionsService";

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionEnder.class);

    private final Supplier<Object> distributedSessions;

    /**
     * @param distributedSessions gives the service of distributed-sessions, or {@code null}
     */
    public SessionEnder(Supplier<Object> distributedSessions) {
        this.distributedSessions = distributedSessions;
    }

    public boolean isDistributed() {
        return distributedSessions.get() != null;
    }

    /**
     * @return {@code false} when the session could not be ended
     */
    public boolean end(LocalSessionRegistry.Tracked tracked) {
        HttpSession session = tracked.getSession();
        Object service = distributedSessions.get();
        if (session == null && service == null) {
            LOGGER.error("Cannot end session {}: distributed-sessions held it and is no longer started",
                    tracked.getRecord().getRef());
            return false;
        }
        // Both when both exist: the session object can date from before distributed-sessions started.
        boolean ended = session == null || invalidate(session, tracked);
        if (service != null) {
            ended &= removeFromSharedStore(service, tracked);
        }
        return ended;
    }

    private static boolean invalidate(HttpSession session, LocalSessionRegistry.Tracked tracked) {
        try {
            session.invalidate();
        } catch (IllegalStateException e) {
            LOGGER.debug("Session {} had already ended", tracked.getRecord().getRef());
        } catch (RuntimeException e) {
            // The message can carry the session ID: log the class only.
            LOGGER.error("Cannot invalidate session {}: {}", tracked.getRecord().getRef(), e.getClass().getName());
            return false;
        }
        return true;
    }

    private static boolean removeFromSharedStore(Object service, LocalSessionRegistry.Tracked tracked) {
        try {
            service.getClass().getMethod("removeSession", String.class).invoke(service, tracked.getId());
            return true;
        } catch (InvocationTargetException e) {
            // The cause can carry the session ID in its message: log its class only.
            LOGGER.error("distributed-sessions could not remove session {}: {}", tracked.getRecord().getRef(),
                    e.getCause() == null ? e.getClass().getName() : e.getCause().getClass().getName());
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.error("Cannot call distributed-sessions to remove session {}: {}", tracked.getRecord().getRef(),
                    e.getClass().getName());
        }
        return false;
    }
}
