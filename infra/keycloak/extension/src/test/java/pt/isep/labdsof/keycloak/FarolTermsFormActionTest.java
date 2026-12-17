package pt.isep.labdsof.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.keycloak.events.Errors;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.http.HttpRequest;
import org.keycloak.models.AuthenticationExecutionModel.Requirement;
import org.keycloak.models.AuthenticatorConfigModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.utils.FormMessage;
import org.keycloak.authentication.FormContext;
import org.keycloak.authentication.ValidationContext;
import org.keycloak.provider.ProviderConfigProperty;
import org.mockito.ArgumentCaptor;

class FarolTermsFormActionTest {

    private static final long NOW = 1797379200L;
    private static final String VERSION = "2026-12-16";

    private final FarolTermsFormAction action = new FarolTermsFormAction(() -> NOW);
    private final ValidationContext context = mock(ValidationContext.class);
    private final HttpRequest request = mock(HttpRequest.class);
    private final MultivaluedMap<String, String> formData = new MultivaluedHashMap<>();
    private final UserModel user = mock(UserModel.class);

    @BeforeEach
    void wire() {
        when(context.getHttpRequest()).thenReturn(request);
        when(request.getDecodedFormParameters()).thenReturn(formData);
        when(context.getUser()).thenReturn(user);
    }

    private void configure(Map<String, String> config) {
        AuthenticatorConfigModel model = new AuthenticatorConfigModel();
        model.setConfig(config);
        when(context.getAuthenticatorConfig()).thenReturn(model);
    }

    @Test
    @DisplayName("US-03 AC-1 the form shows Keycloak's terms box")
    void buildPageShowsTermsBox() {
        LoginFormsProvider form = mock(LoginFormsProvider.class);

        action.buildPage(mock(FormContext.class), form);

        verify(form).setAttribute("termsAcceptanceRequired", true);
    }

    @Test
    @DisplayName("US-03 AC-1 a ticked box with a configured version passes")
    void tickedBoxPasses() {
        formData.add("termsAccepted", "on");
        configure(Map.of("termsVersion", VERSION));

        action.validate(context);

        verify(context).success();
        verify(context, never()).error(anyString());
        verify(context, never()).validationError(any(), any());
    }

    @Test
    @DisplayName("US-03 AC-2 an unticked box refuses the form")
    void untickedBoxRefuses() {
        configure(Map.of("termsVersion", VERSION));

        action.validate(context);

        verify(context).error(Errors.INVALID_REGISTRATION);
        ArgumentCaptor<List<FormMessage>> errors = ArgumentCaptor.captor();
        verify(context).validationError(any(), errors.capture());
        assertThat(errors.getValue()).hasSize(1);
        assertThat(errors.getValue().get(0).getField()).isEqualTo("termsAccepted");
        assertThat(errors.getValue().get(0).getMessage()).isEqualTo("termsAcceptanceRequired");
        verify(context, never()).success();
    }

    static List<Map<String, String>> missingConfigs() {
        return List.of(Map.of(), Map.of("other", "x"), Map.of("termsVersion", "   "));
    }

    @ParameterizedTest
    @MethodSource("missingConfigs")
    @DisplayName("US-03 D4 no version configured refuses every registration")
    void missingVersionRefuses(Map<String, String> config) {
        formData.add("termsAccepted", "on");
        configure(config);

        action.validate(context);

        assertUnavailable();
    }

    @Test
    @DisplayName("US-03 D4 no version configured refuses every registration (no config at all)")
    void noConfigRefuses() {
        formData.add("termsAccepted", "on");
        when(context.getAuthenticatorConfig()).thenReturn(null);

        action.validate(context);

        assertUnavailable();
    }

    @Test
    @DisplayName("US-03 D4 a missing version is reported before an unticked box")
    void missingVersionWinsOverUntickedBox() {
        configure(Map.of());

        action.validate(context);

        assertUnavailable();
    }

    @Test
    @DisplayName("US-03 D4 a config without a map refuses every registration")
    void nullConfigMapRefuses() {
        formData.add("termsAccepted", "on");
        when(context.getAuthenticatorConfig()).thenReturn(new AuthenticatorConfigModel());

        action.validate(context);

        assertUnavailable();
    }

    private void assertUnavailable() {
        verify(context).error(Errors.INVALID_REGISTRATION);
        ArgumentCaptor<List<FormMessage>> errors = ArgumentCaptor.captor();
        verify(context).validationError(any(), errors.capture());
        assertThat(errors.getValue()).hasSize(1);
        assertThat(errors.getValue().get(0).getField()).isEqualTo(FormMessage.GLOBAL);
        assertThat(errors.getValue().get(0).getMessage()).isEqualTo("farolTermsUnavailable");
        verify(context, never()).success();
    }

    @Test
    @DisplayName("US-03 AC-1 a created user gets the version and the time")
    void successWritesAttributes() {
        configure(Map.of("termsVersion", " " + VERSION + " "));

        action.success(context);

        verify(user).setSingleAttribute("farol_terms_version", VERSION);
        verify(user).setSingleAttribute("farol_terms_accepted_at", "1797379200");
    }

    @Test
    @DisplayName("US-03 D4 recording without a version is an error")
    void successWithoutVersionFails() {
        configure(Map.of());

        assertThatThrownBy(() -> action.success(context)).isInstanceOf(IllegalStateException.class);

        verify(user, never()).setSingleAttribute(anyString(), anyString());
    }

    @Test
    @DisplayName("US-03 D2 the factory registers a configurable, required-or-disabled form action")
    void factoryRegistersTheStep() {
        FarolTermsFormActionFactory factory = new FarolTermsFormActionFactory();

        assertThat(factory.getId()).isEqualTo("farol-registration-terms");
        assertThat(factory.isConfigurable()).isTrue();
        List<ProviderConfigProperty> properties = factory.getConfigProperties();
        assertThat(properties).hasSize(1);
        assertThat(properties.get(0).getName()).isEqualTo("termsVersion");
        assertThat(properties.get(0).getType()).isEqualTo(ProviderConfigProperty.STRING_TYPE);
        assertThat(factory.getRequirementChoices()).containsExactly(Requirement.REQUIRED, Requirement.DISABLED);
        assertThat(factory.create(null)).isInstanceOf(FarolTermsFormAction.class);
        assertThat(factory.isUserSetupAllowed()).isFalse();
        assertThat(factory.getDisplayType()).isEqualTo("Farol terms");
        assertThat(factory.getReferenceCategory()).isEqualTo("terms-and-conditions");
        assertThat(factory.getHelpText()).contains("farol_terms_version", "farol_terms_accepted_at");
    }

    @Test
    @DisplayName("US-03 D2 the form action needs no user and has nothing to set up")
    void actionHasNoUserSetup() {
        assertThat(action.requiresUser()).isFalse();
        assertThat(action.configuredFor(null, null, null)).isTrue();
        action.setRequiredActions(null, null, null);
        action.close();

        FarolTermsFormActionFactory factory = new FarolTermsFormActionFactory();
        factory.init(null);
        factory.postInit(null);
        factory.close();
    }
}
