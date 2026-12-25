package org.jahia.community.sessionmanager.graphql;

import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DataFetchingFieldSelectionSet;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLObjectType;
import graphql.schema.SelectedField;
import org.jahia.community.sessionmanager.SessionManagerService;
import org.jahia.community.sessionmanager.audit.Actor;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.community.sessionmanager.core.SessionManager.Action;
import org.jahia.community.sessionmanager.core.SessionRefs;
import org.jahia.modules.graphql.provider.dxm.security.GqlAccessDeniedException;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static graphql.Scalars.GraphQLString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class RefusalEventsTest {

    private static final Actor CALLER = new Actor("mathias", "/users/ma/th/mathias", null, "198.51.100.8", false);
    private static final String REF = SessionRefs.refOf("id-1");

    private final SessionManager manager = mock(SessionManager.class);
    private final GqlAccessDeniedException denied = mock(GqlAccessDeniedException.class);
    private final RefusalEvents.Recorder recorder = new RefusalEvents.Recorder(() -> manager, environment -> CALLER);

    private static DataFetchingEnvironment environment(String parentType, String field) {
        DataFetchingEnvironment environment = mock(DataFetchingEnvironment.class);
        when(environment.getParentType()).thenReturn(GraphQLObjectType.newObject().name(parentType).build());
        when(environment.getField()).thenReturn(new graphql.language.Field(field));
        return environment;
    }

    private static SelectedField selected(String name, Map<String, Object> arguments) {
        SelectedField field = mock(SelectedField.class);
        when(field.getName()).thenReturn(name);
        when(field.getArguments()).thenReturn(arguments);
        return field;
    }

    private static void select(DataFetchingEnvironment environment, SelectedField... fields) {
        DataFetchingFieldSelectionSet selection = mock(DataFetchingFieldSelectionSet.class);
        when(selection.getImmediateFields()).thenReturn(List.of(fields));
        when(environment.getSelectionSet()).thenReturn(selection);
    }

    private DataFetcher<?> wrap(DataFetcher<?> fetcher, DataFetchingEnvironment environment) {
        InstrumentationFieldFetchParameters parameters = mock(InstrumentationFieldFetchParameters.class);
        when(parameters.getEnvironment()).thenReturn(environment);
        when(parameters.getField()).thenReturn(GraphQLFieldDefinition.newFieldDefinition().name("f").type(GraphQLString).build());
        return recorder.instrumentDataFetcher(fetcher, parameters, null);
    }

    private DataFetcher<Object> refusing() {
        return environment -> {
            throw denied;
        };
    }

    @Test
    public void postsAnEventForEachActionOfARequestThatThePlatformRefuses() {
        DataFetchingEnvironment environment = environment("Mutation", "sessionManager");
        select(environment, selected("terminateSession", Map.of("ref", REF)),
                selected("terminateUserSessions", Map.of("userKey", Fixtures.ALICE_KEY)), selected("__typename", Map.of()));

        assertThatThrownBy(() -> wrap(refusing(), environment).get(environment)).isSameAs(denied);

        verify(manager).auditDeniedRequest(Action.END_SESSION, CALLER, REF);
        verify(manager).auditDeniedRequest(Action.END_USER_SESSIONS, CALLER, Fixtures.ALICE_KEY);
    }

    @Test
    public void postsAnEventWhenThePlatformRefusesOneActionOfTheModule() {
        DataFetchingEnvironment environment = environment("SessionManagerMutation", "terminateUserSessions");
        when(environment.getArguments()).thenReturn(Map.of("userKey", Fixtures.ALICE_KEY));

        assertThatThrownBy(() -> wrap(refusing(), environment).get(environment)).isSameAs(denied);

        verify(manager).auditDeniedRequest(Action.END_USER_SESSIONS, CALLER, Fixtures.ALICE_KEY);
    }

    @Test
    public void givesNoTargetWhenTheArgumentIsNotAText() {
        DataFetchingEnvironment environment = environment("Mutation", "sessionManager");
        select(environment, selected("terminateSession", Map.of("ref", 42)), selected("terminateUserSessions", null));

        assertThatThrownBy(() -> wrap(refusing(), environment).get(environment)).isSameAs(denied);

        verify(manager).auditDeniedRequest(Action.END_SESSION, CALLER, null);
        verify(manager).auditDeniedRequest(Action.END_USER_SESSIONS, CALLER, null);
    }

    @Test
    public void postsNothingForARequestThatThePlatformAccepts() throws Exception {
        DataFetchingEnvironment environment = environment("Mutation", "sessionManager");
        DataFetcher<Object> accepting = fetched -> "value";

        assertThat(wrap(accepting, environment).get(environment)).isEqualTo("value");

        verifyNoInteractions(manager);
    }

    @Test
    public void postsNothingForAnotherError() {
        DataFetchingEnvironment environment = environment("SessionManagerMutation", "terminateSession");
        IllegalStateException fault = new IllegalStateException("fault");
        DataFetcher<Object> failing = fetched -> {
            throw fault;
        };

        assertThatThrownBy(() -> wrap(failing, environment).get(environment)).isSameAs(fault);

        verifyNoInteractions(manager);
    }

    @Test
    public void keepsTheDataFetcherOfEveryOtherField() {
        DataFetcher<Object> fetcher = fetched -> "value";

        assertThat(wrap(fetcher, environment("Mutation", "jcr"))).isSameAs(fetcher);
        assertThat(wrap(fetcher, environment("Query", "sessionManager"))).isSameAs(fetcher);
        assertThat(wrap(fetcher, environment("JCRNode", "terminateSession"))).isSameAs(fetcher);
    }

    @Test
    public void aFaultOfTheEventNeverReplacesTheAnswerOfThePlatform() {
        DataFetchingEnvironment environment = environment("SessionManagerMutation", "terminateSession");
        when(environment.getArguments()).thenReturn(Map.of("ref", REF));
        doThrow(new IllegalStateException("fault")).when(manager).auditDeniedRequest(any(), any(), any());

        assertThatThrownBy(() -> wrap(refusing(), environment).get(environment)).isSameAs(denied);
    }

    @Test
    public void postsNothingWhenTheSessionManagerIsNotStarted() {
        RefusalEvents.Recorder stopped = new RefusalEvents.Recorder(() -> null, environment -> CALLER);
        DataFetchingEnvironment environment = environment("SessionManagerMutation", "terminateSession");
        InstrumentationFieldFetchParameters parameters = mock(InstrumentationFieldFetchParameters.class);
        when(parameters.getEnvironment()).thenReturn(environment);

        assertThatThrownBy(() -> stopped.instrumentDataFetcher(refusing(), parameters, null).get(environment))
                .isSameAs(denied);

        verifyNoInteractions(manager);
    }

    @Test
    public void theComponentGivesOneInstrumentationToThePlatform() {
        RefusalEvents component = new RefusalEvents();
        component.setService(mock(SessionManagerService.class));

        assertThat(component.getInstrumentation(null)).isNotNull().isSameAs(component.getInstrumentation(null));
        assertThat(component.getPriority()).isEqualTo(RefusalEvents.PRIORITY);
    }
}
