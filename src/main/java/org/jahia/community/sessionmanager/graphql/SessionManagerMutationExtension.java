package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLTypeExtension;
import org.jahia.modules.graphql.provider.dxm.DXGraphQLProvider;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;

/** Adds the one mutation field of the module. */
@GraphQLTypeExtension(DXGraphQLProvider.Mutation.class)
public final class SessionManagerMutationExtension {

    static final String FIELD = "sessionManager";

    private SessionManagerMutationExtension() {
    }

    @GraphQLField
    @GraphQLName(FIELD)
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    @GraphQLDescription("Ends the sessions of the signed-in users")
    public static SessionManagerMutation sessionManager() {
        return new SessionManagerMutation();
    }
}
