package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.core.SessionRecord;

import java.util.Collection;
import java.util.Collections;

/** The channel of a standalone server: nothing to share. */
public final class LocalOnlyChannel implements ClusterChannel {

    @Override
    public boolean isClusterWide() {
        return false;
    }

    @Override
    public void publish(SessionRecord sessionRecord) {
        // No other node.
    }

    @Override
    public void retract(String ref) {
        // No other node.
    }

    @Override
    public Collection<SessionRecord> records() {
        return Collections.emptyList();
    }

    @Override
    public void broadcast(String message) {
        // No other node.
    }

    @Override
    public void close() {
        // Nothing to release.
    }
}
