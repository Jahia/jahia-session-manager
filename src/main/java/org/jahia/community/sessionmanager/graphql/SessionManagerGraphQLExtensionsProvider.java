package org.jahia.community.sessionmanager.graphql;

import org.jahia.modules.graphql.provider.dxm.DXGraphQLExtensionsProvider;
import org.osgi.service.component.annotations.Component;

/** Registers the GraphQL extensions of this package. */
@Component(service = DXGraphQLExtensionsProvider.class, immediate = true)
public class SessionManagerGraphQLExtensionsProvider implements DXGraphQLExtensionsProvider {
}
