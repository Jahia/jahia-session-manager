package org.jahia.community.sessionmanager.audit;

/** Who asked for an action, read from the request while it is still there. */
public final class Actor {

    private final String name;
    private final String effectiveUser;
    private final String sourceIp;

    /**
     * @param name          the real user
     * @param effectiveUser the account the request runs as, when it is not the real user
     * @param sourceIp      the address of the client
     */
    public Actor(String name, String effectiveUser, String sourceIp) {
        this.name = name;
        this.effectiveUser = effectiveUser;
        this.sourceIp = sourceIp;
    }

    public String getName() {
        return name;
    }

    public String getEffectiveUser() {
        return effectiveUser;
    }

    public String getSourceIp() {
        return sourceIp;
    }
}
