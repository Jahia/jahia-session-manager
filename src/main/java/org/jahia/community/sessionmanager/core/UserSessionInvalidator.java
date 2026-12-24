package org.jahia.community.sessionmanager.core;

/** Makes Jahia refuse the sessions that a user opened before a given time, on every node. */
public interface UserSessionInvalidator {

    /**
     * @param userKey the JCR path of the user node
     * @param time    the sessions created before this time become invalid
     * @return {@code false} when the user node cannot be changed, for example a read-only
     *         external user
     */
    boolean invalidateSessionsBefore(String userKey, long time);

    /**
     * @return the identity of the user, or {@code null} when no user has this key
     */
    UserIdentity lookup(String userKey);

    /**
     * @return {@code true} when this key is the key of the {@code root} user, {@code false} when
     *         the user is another user or does not exist
     * @throws IllegalStateException when the repository cannot answer. The caller then refuses
     *                               the action: the user can be {@code root}.
     */
    boolean isRootUser(String userKey);
}
