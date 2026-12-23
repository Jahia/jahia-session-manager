package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;

/** What the session list covers. */
@GraphQLName("SessionManagerStatus")
@GraphQLDescription("What the session list covers on this server")
public class GqlStatus {

    private final String node;
    private final boolean clusterWide;
    private final boolean distributedSessions;

    public GqlStatus(String node, boolean clusterWide, boolean distributedSessions) {
        this.node = node;
        this.clusterWide = clusterWide;
        this.distributedSessions = distributedSessions;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The node that answers")
    public String getNode() {
        return node;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("True when the list covers every cluster node, false when it covers this node only")
    public boolean isClusterWide() {
        return clusterWide;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("True when the distributed-sessions module stores the sessions")
    public boolean isDistributedSessions() {
        return distributedSessions;
    }
}
