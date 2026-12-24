package org.jahia.community.sessionmanager.audit;

/**
 * Who asked for an action, read from the request while it is still there.
 *
 * @param name          the real user
 * @param effectiveUser the account the request runs as, when it is not the real user
 * @param sourceIp      the address of the client
 */
public record Actor(String name, String effectiveUser, String sourceIp) {
}
