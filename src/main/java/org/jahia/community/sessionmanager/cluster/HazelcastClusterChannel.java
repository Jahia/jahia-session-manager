package org.jahia.community.sessionmanager.cluster;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.IMap;
import com.hazelcast.core.ITopic;
import org.jahia.community.sessionmanager.core.SessionRecord;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Shares the sessions through the Hazelcast instance of the Jahia cluster. The values are plain
 * strings, so no node needs a class of this module to read them.
 * <p>
 * Only {@link ClusterChannelTracker} may name this class: it loads only when Jahia exports the
 * Hazelcast packages, which is in cluster mode.
 */
final class HazelcastClusterChannel implements ClusterChannel {

    static final String SESSIONS_MAP = "jahia-session-manager.sessions";
    static final String MESSAGES_TOPIC = "jahia-session-manager.messages";
    /** The time a session with no timeout stays in the shared list without a new request. */
    private static final int DEFAULT_TTL_SECONDS = 24 * 60 * 60;

    private final IMap<String, String> sessions;
    private final ITopic<String> messages;
    private final String listenerId;

    HazelcastClusterChannel(HazelcastInstance hazelcast, Consumer<String> onMessage) {
        this.sessions = hazelcast.getMap(SESSIONS_MAP);
        this.messages = hazelcast.getTopic(MESSAGES_TOPIC);
        this.listenerId = messages.addMessageListener(message -> onMessage.accept(message.getMessageObject()));
    }

    @Override
    public boolean isClusterWide() {
        return true;
    }

    @Override
    public void publish(SessionRecord sessionRecord) {
        int maxInactive = sessionRecord.getMaxInactiveSeconds();
        int ttl = maxInactive > 0 ? maxInactive : DEFAULT_TTL_SECONDS;
        // Asynchronous: this call runs on a request thread, and a cluster fault must not hold it.
        sessions.setAsync(sessionRecord.getRef(), sessionRecord.encode(), ttl, TimeUnit.SECONDS);
    }

    @Override
    public void retract(String ref) {
        // Asynchronous: a mass expiry of sessions calls this once for each session.
        sessions.removeAsync(ref);
    }

    @Override
    public Collection<SessionRecord> records() {
        return sessions.entrySet().stream().map(HazelcastClusterChannel::decode).filter(Objects::nonNull).toList();
    }

    /**
     * @return the session of the entry, or {@code null} when the value is not a session or when
     *         its reference is not the key of the entry: every node writes a session under its
     *         reference, so another key is not the work of this module
     */
    private static SessionRecord decode(Map.Entry<String, String> entry) {
        SessionRecord sessionRecord = SessionRecord.decode(entry.getValue());
        return sessionRecord != null && sessionRecord.getRef().equals(entry.getKey()) ? sessionRecord : null;
    }

    @Override
    public void broadcast(String message) {
        messages.publish(message);
    }

    @Override
    public void close() {
        messages.removeMessageListener(listenerId);
    }
}
