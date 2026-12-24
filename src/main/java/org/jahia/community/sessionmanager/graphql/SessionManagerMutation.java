package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import graphql.schema.DataFetchingEnvironment;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;

/** The mutations of the module. */
@GraphQLName("SessionManagerMutation")
@GraphQLDescription("Ends the sessions of the signed-in users")
public class SessionManagerMutation {

    static final int MAX_USER_KEY_LENGTH = 1024;

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("terminateSession")
    @GraphQLDescription("Ends one session. Only root can end a session of root: the status is then FORBIDDEN. When "
            + "the server cannot check whether the user is root, no session ends and the status is FAILED")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public GqlTerminationResult terminateSession(
            @GraphQLName("ref") @GraphQLNonNull @GraphQLDescription("The reference of the session") String ref,
            DataFetchingEnvironment environment) {
        if (!SessionRefs.isRef(ref)) {
            throw new DataFetchingException("The session reference is not valid");
        }
        return new GqlTerminationResult(GraphQLSupport.manager()
                .terminateSession(ref, GraphQLSupport.actor(GraphQLSupport.request(environment))));
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("terminateUserSessions")
    @GraphQLDescription("Ends all the sessions of one user, on every cluster node. Only root can end the sessions "
            + "of root: the status is then FORBIDDEN. When the server cannot check whether the user is root, no "
            + "session ends and the status is FAILED")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public GqlTerminationResult terminateUserSessions(
            @GraphQLName("userKey") @GraphQLNonNull @GraphQLDescription("The JCR path of the user") String userKey,
            DataFetchingEnvironment environment) {
        if (userKey == null || !userKey.startsWith("/") || userKey.length() > MAX_USER_KEY_LENGTH) {
            throw new DataFetchingException("The user key is not valid");
        }
        return new GqlTerminationResult(GraphQLSupport.manager()
                .terminateUserSessions(userKey, GraphQLSupport.actor(GraphQLSupport.request(environment))));
    }
}
