package org.jahia.community.sessionmanager.core;

import java.util.Objects;

/**
 * The user of a session.
 *
 * @param userKey  the JCR path of the user node, never {@code null}
 * @param username the user name, never {@code null}
 */
public record UserIdentity(String userKey, String username) {

    public UserIdentity {
        Objects.requireNonNull(userKey, "userKey");
        username = username == null ? "" : username;
    }
}
