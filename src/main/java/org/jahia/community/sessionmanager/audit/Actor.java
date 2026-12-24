package org.jahia.community.sessionmanager.audit;

/**
 * Who asked for an action, read from the request while it is still there.
 *
 * @param name          the real user
 * @param path          the local JCR path of the real user, or {@code null} when it is not known
 * @param effectiveUser the account that an elevated request runs as, or {@code null} with no elevation
 * @param sourceIp      the address of the client
 * @param isRoot        {@code true} when the request runs as {@code root} with no elevation
 */
public record Actor(String name, String path, String effectiveUser, String sourceIp, boolean isRoot) {

    /**
     * An administrator that another cluster node names in a message. This node did not see the
     * request, so it knows neither the address nor the account of the request.
     */
    public static Actor relayed(String name, String path) {
        return new Actor(name, path, null, null, false);
    }
}
