package org.jahia.community.sessionmanager.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLTypeExtension;
import org.jahia.modules.graphql.provider.dxm.DXGraphQLProvider;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;

/** Adds the one query field of the module. */
@GraphQLTypeExtension(DXGraphQLProvider.Query.class)
public final class SessionManagerQueryExtension {

    private SessionManagerQueryExtension() {
    }

    @GraphQLField
    @GraphQLName("sessionManager")
    @GraphQLRequiresPermission(GraphQLSupport.PERMISSION)
    @GraphQLDescription("The sessions of the signed-in users")
    public static SessionManagerQuery sessionManager() {
        return new SessionManagerQuery();
    }
}
