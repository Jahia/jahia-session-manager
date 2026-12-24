package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.community.sessionmanager.core.TerminationResult;

/** The result of a mutation. */
@GraphQLName("SessionManagerTerminationResult")
@GraphQLDescription("The result of a request to end sessions")
public class GqlTerminationResult {

    private final TerminationResult result;

    public GqlTerminationResult(TerminationResult result) {
        this.result = result;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("TERMINATED, REQUESTED (sent to another cluster node), PARTIAL (the sessions that the module knows are ended, "
            + "but the user could not be marked), NOT_FOUND, FORBIDDEN (the user is root and the administrator is not: "
            + "only root can end a session of root) or FAILED (the server could not end the sessions, or it ended "
            + "none because it could not check whether the user is root)")
    public String getStatus() {
        return result.status().name();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLDescription("The number of sessions that the server knew for this request")
    public int getCount() {
        return result.count();
    }
}
