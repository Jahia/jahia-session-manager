package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.cluster.ClusterChannel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A cluster channel in memory, which records what the manager sends. */
final class FakeCluster implements ClusterChannel {

    final Map<String, SessionRecord> shared = new LinkedHashMap<>();
    final List<String> messages = new ArrayList<>();
    /** {@code true} to fail as Hazelcast does during a cluster fault. */
    boolean broken;
    /** {@code true} to fail only when the manager sends a message. */
    boolean deaf;

    private void failWhenBroken() {
        if (broken) {
            throw new IllegalStateException("the cluster is not reachable");
        }
    }

    @Override
    public boolean isClusterWide() {
        return true;
    }

    @Override
    public void publish(SessionRecord sessionRecord) {
        failWhenBroken();
        shared.put(sessionRecord.getRef(), sessionRecord);
    }

    @Override
    public void retract(String ref) {
        failWhenBroken();
        shared.remove(ref);
    }

    @Override
    public Collection<SessionRecord> records() {
        failWhenBroken();
        return new ArrayList<>(shared.values());
    }

    @Override
    public void broadcast(String message) {
        failWhenBroken();
        if (deaf) {
            throw new IllegalStateException("the topic is not reachable");
        }
        messages.add(message);
    }

    @Override
    public void close() {
        // Nothing to release.
    }
}
