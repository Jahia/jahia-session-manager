package org.jahia.community.sessionmanager.core;

import java.util.Objects;

/** The user of a session: the JCR path of the user node, and the user name. */
public final class UserIdentity {

    private final String userKey;
    private final String username;

    public UserIdentity(String userKey, String username) {
        this.userKey = Objects.requireNonNull(userKey, "userKey");
        this.username = username == null ? "" : username;
    }

    public String getUserKey() {
        return userKey;
    }

    public String getUsername() {
        return username;
    }
}
