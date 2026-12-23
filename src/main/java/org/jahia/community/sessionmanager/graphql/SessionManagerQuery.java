package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import graphql.schema.DataFetchingEnvironment;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** The queries of the module. */
@GraphQLName("SessionManagerQuery")
@GraphQLDescription("The sessions of the signed-in users")
public class SessionManagerQuery {

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("sessions")
    @GraphQLDescription("The sessions of the signed-in users, the most recently used first")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public List<GqlSession> getSessions(
            @GraphQLName("user") @GraphQLDescription("Keeps the users whose name contains this text") String user,
            DataFetchingEnvironment environment) {
        String currentRef = GraphQLSupport.currentRef(GraphQLSupport.request(environment));
        String filter = user == null ? "" : user.trim().toLowerCase(Locale.ROOT);
        return GraphQLSupport.manager().listSessions().stream()
                .filter(sessionRecord -> filter.isEmpty()
                        || sessionRecord.getUsername().toLowerCase(Locale.ROOT).contains(filter))
                .map(sessionRecord -> new GqlSession(sessionRecord, sessionRecord.getRef().equals(currentRef)))
                .collect(Collectors.toList());
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("status")
    @GraphQLDescription("What the session list covers on this server")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    public GqlStatus getStatus() {
        SessionManager manager = GraphQLSupport.manager();
        return new GqlStatus(manager.getNode(), manager.isClusterWide(), manager.isDistributed());
    }
}
