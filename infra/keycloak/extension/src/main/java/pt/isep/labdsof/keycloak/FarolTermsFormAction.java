package pt.isep.labdsof.keycloak;

import jakarta.ws.rs.core.MultivaluedMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import org.keycloak.authentication.FormAction;
import org.keycloak.authentication.FormContext;
import org.keycloak.authentication.ValidationContext;
import org.keycloak.events.Errors;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.AuthenticatorConfigModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.utils.FormMessage;

/**
 * Registration terms step: validates the {@code termsAccepted} box like Keycloak's own step and, once the user
 * exists, records which terms version was accepted and when, so the token can carry the proof.
 */
public class FarolTermsFormAction implements FormAction {

    public static final String PROVIDER_ID = "farol-registration-terms";
    public static final String FIELD = "termsAccepted";
    public static final String CONFIG_VERSION = "termsVersion";
    public static final String VERSION_ATTRIBUTE = "farol_terms_version";
    public static final String ACCEPTED_AT_ATTRIBUTE = "farol_terms_accepted_at";

    private final LongSupplier epochSeconds;

    public FarolTermsFormAction(LongSupplier epochSeconds) {
        this.epochSeconds = epochSeconds;
    }

    @Override
    public void buildPage(FormContext context, LoginFormsProvider form) {
        form.setAttribute("termsAcceptanceRequired", true);
    }

    @Override
    public void validate(ValidationContext context) {
        // Checked first: without a configured version every registration fails, ticked or not.
        if (configuredVersion(context) == null) {
            refuse(context, new FormMessage(FormMessage.GLOBAL, "farolTermsUnavailable"));
            return;
        }
        MultivaluedMap<String, String> formData = context.getHttpRequest().getDecodedFormParameters();
        if (!formData.containsKey(FIELD)) {
            context.error(Errors.INVALID_REGISTRATION);
            context.validationError(formData, List.of(new FormMessage(FIELD, "termsAcceptanceRequired")));
            return;
        }
        context.success();
    }

    @Override
    public void success(FormContext context) {
        String version = configuredVersion(context);
        if (version == null) {
            throw new IllegalStateException("No terms version configured (" + CONFIG_VERSION + ")");
        }
        UserModel user = context.getUser();
        user.setSingleAttribute(VERSION_ATTRIBUTE, version);
        user.setSingleAttribute(ACCEPTED_AT_ATTRIBUTE, Long.toString(epochSeconds.getAsLong()));
    }

    private static void refuse(ValidationContext context, FormMessage message) {
        context.error(Errors.INVALID_REGISTRATION);
        context.validationError(context.getHttpRequest().getDecodedFormParameters(), List.of(message));
    }

    /** The configured terms version, or null when it is missing or blank. */
    private static String configuredVersion(FormContext context) {
        AuthenticatorConfigModel config = context.getAuthenticatorConfig();
        Map<String, String> values = config == null ? null : config.getConfig();
        String version = values == null ? null : values.get(CONFIG_VERSION);
        if (version == null || version.isBlank()) {
            return null;
        }
        return version.strip();
    }

    @Override
    public boolean requiresUser() {
        return false;
    }

    @Override
    public boolean configuredFor(KeycloakSession session, RealmModel realm, UserModel user) {
        return true;
    }

    @Override
    public void setRequiredActions(KeycloakSession session, RealmModel realm, UserModel user) {
        // Nothing to set up: the step only validates and records.
    }

    @Override
    public void close() {
        // No resources held.
    }
}
