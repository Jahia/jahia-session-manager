package org.jahia.community.sessionmanager.core;

/** The key of a user in a request: the JCR path of the user. */
public final class UserKeys {

    /** The longest key that the module reads. */
    public static final int MAX_LENGTH = 1024;

    private UserKeys() {
    }

    /** @return {@code true} when the value has the form of a JCR path of the accepted length */
    public static boolean isUserKey(String value) {
        return value != null && value.startsWith("/") && value.length() <= MAX_LENGTH;
    }
}
