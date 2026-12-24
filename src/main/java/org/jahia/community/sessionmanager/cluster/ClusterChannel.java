package org.jahia.community.sessionmanager.cluster;

import org.jahia.community.sessionmanager.core.SessionRecord;

import java.util.Collection;

/**
 * What the nodes of a cluster share: the list of the sessions, and the requests to end a session
 * that another node holds.
 */
public interface ClusterChannel {

    /** {@code S:<ref>}: a node ended this session. Every node refuses it and drops it. */
    String END_SESSION = "S:";
    /** {@code R:<ref>:<actor>}: the node that holds this session ends it and posts the result. */
    String REQUEST_END_SESSION = "R:";
    /** {@code U:<time>:<userKey>}: every node ends the sessions of this user that started before the time. */
    String END_USER_SESSIONS = "U:";
    char SEPARATOR = ':';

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
