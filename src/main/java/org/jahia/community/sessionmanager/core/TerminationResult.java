package org.jahia.community.sessionmanager.core;

/** The result of a request to end sessions. */
public final class TerminationResult {

    /** What happened. */
    public enum Status {
        /** This node ended the sessions, or Jahia now refuses them. */
        TERMINATED,
        /** Another node holds the session: the request was sent to the cluster. */
        REQUESTED,
        /**
         * The module ended the sessions that it knows, but Jahia could not mark the user. A session
         * that the module does not know, or a "remember me" cookie, still works.
         */
        PARTIAL,
        /** No session or no user matches. */
        NOT_FOUND,
        /** The session exists, but the server could not end it. */
        FAILED
    }

    private final Status status;
    private final int count;

    public TerminationResult(Status status, int count) {
        this.status = status;
        this.count = count;
    }

    public Status getStatus() {
        return status;
    }

    /** The number of sessions that the module knew for this request. */
    public int getCount() {
        return count;
    }
}
