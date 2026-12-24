package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.community.sessionmanager.core.SessionRecord;

import java.time.Instant;

/** One session, as the API shows it. It has no session ID. */
@GraphQLName("SessionManagerSession")
@GraphQLDescription("One HTTP session of a signed-in user")
public class GqlSession {

    private final SessionRecord sessionRecord;
    private final boolean current;

    public GqlSession(SessionRecord sessionRecord, boolean current) {
        this.sessionRecord = sessionRecord;
        this.current = current;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The reference of the session: a hash of its ID, never the ID")
    public String getRef() {
        return sessionRecord.getRef();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The JCR path of the user")
    public String getUserKey() {
        return sessionRecord.getUserKey();
    }

    @GraphQLField
    @GraphQLNonNull
    public String getUsername() {
        return sessionRecord.getUsername();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("When the session started, in ISO 8601 format, UTC")
    public String getCreationTime() {
        return Instant.ofEpochMilli(sessionRecord.getCreationTime()).toString();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The last request that the module saw, in ISO 8601 format, UTC")
    public String getLastAccessTime() {
        return Instant.ofEpochMilli(sessionRecord.getLastAccessTime()).toString();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The idle time after which the session ends, in seconds. Zero or less: no timeout")
    public int getMaxInactiveSeconds() {
        return sessionRecord.getMaxInactiveSeconds();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The address of the client at the last request")
    public String getSourceIp() {
        return sessionRecord.getSourceIp();
    }

    @GraphQLField
    @GraphQLNonNull
    public String getUserAgent() {
        return sessionRecord.getUserAgent();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The cluster node that served the last request")
    public String getNode() {
        return sessionRecord.getNode();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("True for the session that sent this query")
    public boolean isCurrent() {
        return current;
    }
}
