package org.jahia.community.sessionmanager.core;

/** The key of a user in a request: the JCR path of the user. */
public final class UserKeys {

    /** The longest key that the module reads. */
    public static final int MAX_LENGTH = 1024;
    /** The longest path that the module copies from a refused request to an event. */
    public static final int MAX_PATH_LENGTH = 255;

    private static final String SITES = "sites";
    private static final String USERS = "users";

    private UserKeys() {
    }

    /** @return {@code true} when the value has the form of a JCR path of the accepted length */
    public static boolean isUserKey(String value) {
        return value != null && value.startsWith("/") && value.length() <= MAX_LENGTH;
    }

    /** @return {@code true} when the value has the form of the JCR path of a user, in the folder of the users */
    public static boolean isUserPath(String value) {
        if (value == null || value.length() > MAX_PATH_LENGTH || !value.startsWith("/")) {
            return false;
        }
        // The limit -1 keeps an empty last segment, so a path that ends with "/" has one.
        String[] segments = value.substring(1).split("/", -1);
        int users = segments.length > 2 && SITES.equals(segments[0]) ? 2 : 0;
        if (segments.length < users + 2 || !USERS.equals(segments[users])) {
            return false;
        }
        for (String segment : segments) {
            if (segment.isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
