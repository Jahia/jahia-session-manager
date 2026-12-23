package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.core.SessionRecord;

import java.util.Collection;

/**
 * What the nodes of a cluster share: the list of the sessions, and the requests to end a session
 * that another node holds.
 */
public interface ClusterChannel {

    /** A message that asks every node to end the session with this reference. */
    String END_SESSION = "S:";
    /** A message that asks every node to end the sessions of this user key. */
    String END_USER_SESSIONS = "U:";

    /** @return {@code false} on a standalone server: the list then covers this node only */
    boolean isClusterWide();

    /** Adds or updates a session in the shared list. */
    void publish(SessionRecord record);

    /** Removes a session from the shared list. */
    void retract(String ref);

    /** @return the sessions of every node; empty when {@link #isClusterWide()} is false */
    Collection<SessionRecord> records();

    /** Sends a message to every node, this node included. */
    void broadcast(String message);

    void close();
}
