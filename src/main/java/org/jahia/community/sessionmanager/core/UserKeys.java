package org.jahia.community.sessionmanager.core;

import java.util.regex.Pattern;

/** The key of a user in a request: the JCR path of the user. */
public final class UserKeys {

    /** The longest key that the module reads. */
    public static final int MAX_LENGTH = 1024;
    /** The longest path that the module copies from a refused request to an event. */
    public static final int MAX_PATH_LENGTH = 255;

    /** A user of the server, or a user of a site. */
    private static final Pattern USER_PATH = Pattern.compile("(/sites/[^/]+)?/users(/[^/]+)+");

    private UserKeys() {
    }

    /** @return {@code true} when the value has the form of a JCR path of the accepted length */
    public static boolean isUserKey(String value) {
        return value != null && value.startsWith("/") && value.length() <= MAX_LENGTH;
    }

    /** @return {@code true} when the value has the form of the JCR path of a user, in the folder of the users */
    public static boolean isUserPath(String value) {
        return value != null && value.length() <= MAX_PATH_LENGTH && USER_PATH.matcher(value).matches();
    }
}
