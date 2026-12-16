package pt.isep.labdsof.keycloak;

import java.util.List;
import org.keycloak.Config;
import org.keycloak.authentication.FormAction;
import org.keycloak.authentication.FormActionFactory;
import org.keycloak.common.util.Time;
import org.keycloak.models.AuthenticationExecutionModel.Requirement;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.provider.ProviderConfigProperty;

/** Registers {@link FarolTermsFormAction}; the terms version is set per flow execution in the realm. */
public class FarolTermsFormActionFactory implements FormActionFactory {

    private static final Requirement[] REQUIREMENT_CHOICES = {Requirement.REQUIRED, Requirement.DISABLED};

    private static final List<ProviderConfigProperty> CONFIG = List.of(new ProviderConfigProperty(
            FarolTermsFormAction.CONFIG_VERSION,
            "Terms version",
            "Version of the terms recorded on every new account, for example 2026-12-16.",
            ProviderConfigProperty.STRING_TYPE,
            null));

    @Override
    public String getId() {
        return FarolTermsFormAction.PROVIDER_ID;
    }

    @Override
    public String getDisplayType() {
        return "Farol terms";
    }

    @Override
    public String getReferenceCategory() {
        return "terms-and-conditions";
    }

    @Override
    public String getHelpText() {
        return "Asks the user to accept the terms and records the accepted version and time in the user "
                + "attributes farol_terms_version and farol_terms_accepted_at.";
    }

    @Override
    public boolean isConfigurable() {
        return true;
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG;
    }

    @Override
    public Requirement[] getRequirementChoices() {
        return REQUIREMENT_CHOICES;
    }

    @Override
    public boolean isUserSetupAllowed() {
        return false;
    }

    @Override
    public FormAction create(KeycloakSession session) {
        return new FarolTermsFormAction(() -> Time.currentTime());
    }

    @Override
    public void init(Config.Scope config) {
        // No provider-level configuration.
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // Nothing to wire after start-up.
    }

    @Override
    public void close() {
        // No resources held.
    }
}
