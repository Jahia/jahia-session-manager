package org.jahia.community.sessionmanager.cluster;

import com.hazelcast.core.HazelcastInstance;

import java.util.function.Consumer;

/**
 * The one place that casts the tracked service to a Hazelcast type. The Java runtime links this
 * class at its first use, so a missing Hazelcast package fails here, as a {@link LinkageError}
 * that {@link ClusterChannelTracker} handles.
 */
final class HazelcastChannels {

    private HazelcastChannels() {
    }

    static ClusterChannel open(Object hazelcast, Consumer<String> onMessage) {
        return new HazelcastClusterChannel((HazelcastInstance) hazelcast, onMessage);
    }
}
