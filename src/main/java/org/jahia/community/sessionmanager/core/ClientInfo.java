package org.jahia.community.sessionmanager.core;

import javax.servlet.http.HttpServletRequest;

/**
 * Where a request comes from.
 *
 * @param sourceIp  the address of the client, never {@code null}
 * @param userAgent the user agent of the client, with printable characters only and a limited length
 */
public record ClientInfo(String sourceIp, String userAgent) {

    static final int MAX_USER_AGENT_LENGTH = 256;

    public ClientInfo {
        sourceIp = sourceIp == null ? "" : sourceIp;
        userAgent = sanitize(userAgent);
    }

    /**
     * Reads the address that the servlet container gives. Behind a reverse proxy, the container
     * must resolve the client address itself (the RemoteIpValve of Tomcat). The module does not
     * read {@code X-Forwarded-For}: any client can send that header.
     */
    public static ClientInfo of(HttpServletRequest request) {
        return new ClientInfo(request.getRemoteAddr(), request.getHeader("User-Agent"));
    }

    /** A client controls its user agent, so keep printable characters only, and limit the length. */
    private static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder(Math.min(value.length(), MAX_USER_AGENT_LENGTH));
        for (int i = 0; i < value.length() && clean.length() < MAX_USER_AGENT_LENGTH; i++) {
            char c = value.charAt(i);
            clean.append(c < ' ' || c == 0x7f ? ' ' : c);
        }
        return clean.toString();
    }
}
