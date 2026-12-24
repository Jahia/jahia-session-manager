package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.core.SessionRecord;

import java.util.Collection;

/**
 * What the nodes of a cluster share: the list of the sessions, and the requests to end a session
 * that another node holds.
 */
public interface ClusterChannel {

    /** The prefix of a message of the type {@link ClusterMessage.Type#END_SESSION}. */
    String END_SESSION = "S:";
    /** The prefix of a message of the type {@link ClusterMessage.Type#REQUEST_END_SESSION}. */
    String REQUEST_END_SESSION = "R:";
    /** The prefix of a message of the type {@link ClusterMessage.Type#END_USER_SESSIONS}. */
    String END_USER_SESSIONS = "U:";

    /** @return {@code false} on a standalone server: the list then covers this node only */
    boolean isClusterWide();

    /** Adds or updates a session in the shared list. */
    void publish(SessionRecord sessionRecord);

    /** Removes a session from the shared list. */
    void retract(String ref);

    /** @return the sessions of every node; empty when {@link #isClusterWide()} is false */
    Collection<SessionRecord> records();

    /** Sends a message to every node, this node included. */
    void broadcast(String message);

    void close();
}
