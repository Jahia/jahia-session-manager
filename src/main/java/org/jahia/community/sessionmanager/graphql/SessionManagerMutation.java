package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import graphql.schema.DataFetchingEnvironment;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionManager.Action;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.community.sessionmanager.core.UserKeys;
import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;

/** The mutations of the module. */
@GraphQLName(SessionManagerMutation.TYPE)
@GraphQLDescription("Ends the sessions of the signed-in users")
public class SessionManagerMutation {

    static final String TYPE = "SessionManagerMutation";
    static final String FIELD_TERMINATE_SESSION = "terminateSession";
    static final String FIELD_TERMINATE_USER_SESSIONS = "terminateUserSessions";
    static final String ARGUMENT_REF = "ref";
    static final String ARGUMENT_USER_KEY = "userKey";

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName(FIELD_TERMINATE_SESSION)
    @GraphQLDescription("Ends one session. Only root can end a session of root: the status is then FORBIDDEN. When "
            + "the server cannot check whether the user is root, no session ends and the status is FAILED")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public GqlTerminationResult terminateSession(
            @GraphQLName(ARGUMENT_REF) @GraphQLNonNull @GraphQLDescription("The reference of the session")
            String ref,
            DataFetchingEnvironment environment) {
        Actor actor = GraphQLSupport.actor(GraphQLSupport.request(environment));
        return terminateSession(ref, actor, GraphQLSupport.managerFor(actor, GraphQLSupport::service));
    }

    GqlTerminationResult terminateSession(String ref, Actor actor, SessionManager manager) {
        if (!SessionRefs.isRef(ref)) {
            manager.auditInvalidRequest(Action.END_SESSION, actor,
                    "the session reference is not valid: " + lengthOf(ref));
            throw new DataFetchingException("The session reference is not valid");
        }
        return new GqlTerminationResult(manager.terminateSession(ref, actor));
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName(FIELD_TERMINATE_USER_SESSIONS)
    @GraphQLDescription("Ends all the sessions of one user, on every cluster node. Only root can end the sessions "
            + "of root: the status is then FORBIDDEN. When the server cannot check whether the user is root, no "
            + "session ends and the status is FAILED")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public GqlTerminationResult terminateUserSessions(
            @GraphQLName(ARGUMENT_USER_KEY) @GraphQLNonNull @GraphQLDescription("The JCR path of the user")
            String userKey,
            DataFetchingEnvironment environment) {
        Actor actor = GraphQLSupport.actor(GraphQLSupport.request(environment));
        return terminateUserSessions(userKey, actor, GraphQLSupport.managerFor(actor, GraphQLSupport::service));
    }

    GqlTerminationResult terminateUserSessions(String userKey, Actor actor, SessionManager manager) {
        if (!UserKeys.isUserKey(userKey)) {
            manager.auditInvalidRequest(Action.END_USER_SESSIONS, actor,
                    "the user key is not valid: " + lengthOf(userKey));
            throw new DataFetchingException("The user key is not valid");
        }
        return new GqlTerminationResult(manager.terminateUserSessions(userKey, actor));
    }

    /** The size of a value for an event: the event never holds a value that has no valid form. */
    private static String lengthOf(String value) {
        return value == null ? "no value" : value.length() + " characters";
    }
}
