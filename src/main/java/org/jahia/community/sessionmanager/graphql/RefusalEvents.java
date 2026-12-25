package org.jahia.community.sessionmanager.graphql;

import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLNamedType;
import graphql.schema.SelectedField;
import org.jahia.community.sessionmanager.SessionManagerService;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionManager.Action;
import org.jahia.modules.graphql.provider.dxm.config.DXGraphQLConfig;
import org.jahia.modules.graphql.provider.dxm.instrumentation.JahiaInstrumentation;
import org.jahia.modules.graphql.provider.dxm.security.GqlAccessDeniedException;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Posts the event of a request to end sessions that the platform refuses: the caller does not
 * hold the permission of the module, or the API scope of the request does not give the module.
 * The platform takes that decision before it calls the module, so the module reads it from the
 * GraphQL execution. Every other field keeps its data fetcher.
 */
@Component(service = JahiaInstrumentation.class, immediate = true)
public class RefusalEvents implements JahiaInstrumentation {

    static final int PRIORITY = 100;
    /** The name of the root mutation type of the platform. */
    static final String ROOT_MUTATION_TYPE = "Mutation";

    private static final Logger LOGGER = LoggerFactory.getLogger(RefusalEvents.class);

    private Instrumentation instrumentation;

    @Reference
    public void setService(SessionManagerService service) {
        instrumentation = new Recorder(service::getManager,
                environment -> GraphQLSupport.actor(GraphQLSupport.request(environment)));
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }

    @Override
    public Instrumentation getInstrumentation(DXGraphQLConfig config) {
        return instrumentation;
    }

    /** Wraps the data fetchers of the mutation of the module. */
    static final class Recorder extends SimplePerformantInstrumentation {

        private final Supplier<SessionManager> manager;
        private final Function<DataFetchingEnvironment, Actor> actor;

        Recorder(Supplier<SessionManager> manager, Function<DataFetchingEnvironment, Actor> actor) {
            this.manager = manager;
            this.actor = actor;
        }

        @Override
        public DataFetcher<?> instrumentDataFetcher(DataFetcher<?> dataFetcher,
                                                    InstrumentationFieldFetchParameters parameters,
                                                    InstrumentationState state) {
            DataFetchingEnvironment environment = parameters.getEnvironment();
            String type = environment.getParentType() instanceof GraphQLNamedType named ? named.getName() : null;
            String field = environment.getFieldDefinition().getName();
            boolean entry = ROOT_MUTATION_TYPE.equals(type) && SessionManagerMutationExtension.FIELD.equals(field);
            if (!entry && !SessionManagerMutation.TYPE.equals(type)) {
                return dataFetcher;
            }
            return fetched -> {
                try {
                    return dataFetcher.get(fetched);
                } catch (GqlAccessDeniedException e) {
                    postRefusal(fetched, entry);
                    throw e;
                }
            };
        }

        /** A fault here must not replace the answer of the platform. */
        private void postRefusal(DataFetchingEnvironment environment, boolean entry) {
            try {
                SessionManager sessionManager = manager.get();
                if (sessionManager == null) {
                    return;
                }
                Actor caller = actor.apply(environment);
                if (entry) {
                    for (SelectedField selected : environment.getSelectionSet().getImmediateFields()) {
                        post(sessionManager, caller, selected.getName(), selected.getArguments());
                    }
                } else {
                    post(sessionManager, caller, environment.getFieldDefinition().getName(), environment.getArguments());
                }
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("Cannot post the event of a refused request to end sessions: {}", e.getClass().getName());
            }
        }

        private static void post(SessionManager sessionManager, Actor caller, String field,
                                 Map<String, Object> arguments) {
            if (SessionManagerMutation.FIELD_TERMINATE_SESSION.equals(field)) {
                sessionManager.auditDeniedRequest(Action.END_SESSION, caller,
                        text(arguments, SessionManagerMutation.ARGUMENT_REF));
            } else if (SessionManagerMutation.FIELD_TERMINATE_USER_SESSIONS.equals(field)) {
                sessionManager.auditDeniedRequest(Action.END_USER_SESSIONS, caller,
                        text(arguments, SessionManagerMutation.ARGUMENT_USER_KEY));
            }
        }

        private static String text(Map<String, Object> arguments, String name) {
            return arguments != null && arguments.get(name) instanceof String value ? value : null;
        }
    }
}
