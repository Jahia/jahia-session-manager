package org.jahia.community.sessionmanager.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/**
 * The public reference of a session: the SHA-256 hash of its ID, in hexadecimal.
 * <p>
 * The session ID is a credential, so the module never shows, logs or sends it. The hash is the
 * same value that {@code org.jahia.utils.SessionIdHashingUtils} writes in the Jahia logs, so an
 * entry of this module matches a line of {@code jahia_access.log}.
 */
public final class SessionRefs {

    /** The length of a reference: a SHA-256 hash in hexadecimal. */
    public static final int REF_LENGTH = 64;

    private static final Pattern REF = Pattern.compile("[0-9a-f]{64}");
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private SessionRefs() {
    }

    public static String refOf(String sessionId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(HEX[(b >> 4) & 0xf]).append(HEX[b & 0xf]);
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // Every Java runtime provides SHA-256.
            throw new IllegalStateException(e);
        }
    }

    public static boolean isRef(String value) {
        return value != null && REF.matcher(value).matches();
    }
}
