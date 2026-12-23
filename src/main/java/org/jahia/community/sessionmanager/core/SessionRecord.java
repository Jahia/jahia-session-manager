package org.jahia.community.sessionmanager.core;

import java.util.Objects;

/**
 * What the module knows about one HTTP session of a signed-in user. Immutable.
 * <p>
 * A record never holds the session ID. {@link #getRef()} is a hash of it: see {@link SessionRefs}.
 */
public final class SessionRecord {

    private static final String SEPARATOR = "\u001f";
    private static final int FIELD_COUNT = 9;

    private final String ref;
    private final String userKey;
    private final String username;
    private final long creationTime;
    private final long lastAccessTime;
    private final int maxInactiveSeconds;
    private final String sourceIp;
    private final String userAgent;
    private final String node;

    private SessionRecord(Builder builder) {
        this.ref = Objects.requireNonNull(builder.ref, "ref");
        this.userKey = Objects.requireNonNull(builder.userKey, "userKey");
        this.username = clean(builder.username);
        this.creationTime = builder.creationTime;
        this.lastAccessTime = builder.lastAccessTime;
        this.maxInactiveSeconds = builder.maxInactiveSeconds;
        this.sourceIp = clean(builder.sourceIp);
        this.userAgent = clean(builder.userAgent);
        this.node = clean(builder.node);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Returns a copy with the values that change at each request. */
    public SessionRecord seenAt(long time, String newSourceIp, String newUserAgent, int newMaxInactiveSeconds) {
        return toBuilder().lastAccessTime(time).sourceIp(newSourceIp).userAgent(newUserAgent)
                .maxInactiveSeconds(newMaxInactiveSeconds).build();
    }

    /** A session with no timeout (zero or less) never expires. */
    public boolean isExpiredAt(long time) {
        return maxInactiveSeconds > 0 && lastAccessTime + maxInactiveSeconds * 1000L < time;
    }

    /** One string that another cluster node can decode, whatever its class loader. */
    public String encode() {
        return String.join(SEPARATOR, ref, userKey, username, Long.toString(creationTime), Long.toString(lastAccessTime),
                Integer.toString(maxInactiveSeconds), sourceIp, userAgent, node);
    }

    /**
     * @return the record, or {@code null} when the text is not a record
     */
    public static SessionRecord decode(String text) {
        if (text == null) {
            return null;
        }
        String[] fields = text.split(SEPARATOR, -1);
        if (fields.length != FIELD_COUNT || !SessionRefs.isRef(fields[0]) || fields[1].isEmpty()) {
            return null;
        }
        try {
            return builder().ref(fields[0]).userKey(fields[1]).username(fields[2])
                    .creationTime(Long.parseLong(fields[3])).lastAccessTime(Long.parseLong(fields[4]))
                    .maxInactiveSeconds(Integer.parseInt(fields[5])).sourceIp(fields[6]).userAgent(fields[7])
                    .node(fields[8]).build();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Builder toBuilder() {
        return builder().ref(ref).userKey(userKey).username(username).creationTime(creationTime)
                .lastAccessTime(lastAccessTime).maxInactiveSeconds(maxInactiveSeconds).sourceIp(sourceIp)
                .userAgent(userAgent).node(node);
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace(SEPARATOR, " ");
    }

    public String getRef() {
        return ref;
    }

    public String getUserKey() {
        return userKey;
    }

    public String getUsername() {
        return username;
    }

    public long getCreationTime() {
        return creationTime;
    }

    public long getLastAccessTime() {
        return lastAccessTime;
    }

    public int getMaxInactiveSeconds() {
        return maxInactiveSeconds;
    }

    public String getSourceIp() {
        return sourceIp;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public String getNode() {
        return node;
    }

    /** Builder of {@link SessionRecord}. */
    public static final class Builder {
        private String ref;
        private String userKey;
        private String username;
        private long creationTime;
        private long lastAccessTime;
        private int maxInactiveSeconds;
        private String sourceIp;
        private String userAgent;
        private String node;

        private Builder() {
        }

        public Builder ref(String value) {
            this.ref = value;
            return this;
        }

        public Builder userKey(String value) {
            this.userKey = value;
            return this;
        }

        public Builder username(String value) {
            this.username = value;
            return this;
        }

        public Builder creationTime(long value) {
            this.creationTime = value;
            return this;
        }

        public Builder lastAccessTime(long value) {
            this.lastAccessTime = value;
            return this;
        }

        public Builder maxInactiveSeconds(int value) {
            this.maxInactiveSeconds = value;
            return this;
        }

        public Builder sourceIp(String value) {
            this.sourceIp = value;
            return this;
        }

        public Builder userAgent(String value) {
            this.userAgent = value;
            return this;
        }

        public Builder node(String value) {
            this.node = value;
            return this;
        }

        public SessionRecord build() {
            return new SessionRecord(this);
        }
    }
}
