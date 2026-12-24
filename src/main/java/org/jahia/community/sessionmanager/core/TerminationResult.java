package org.jahia.community.sessionmanager.core;

/**
 * The result of a request to end sessions.
 *
 * @param status what happened
 * @param count  the number of sessions that the module knew for this request
 */
public record TerminationResult(Status status, int count) {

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
        /** The sessions are those of {@code root}, and the administrator is not {@code root}. Nothing ended. */
        FORBIDDEN,
        /**
         * The server could not end the sessions, or it ended none because it could not check whether
         * the user is {@code root}. The server log gives the cause.
         */
        FAILED
    }
}
