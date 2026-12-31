package it.eng.connector.dcp;

import it.eng.tools.auth.AuthenticationModeResolver;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Bridges the connector's {@code application.auth.dcp.enabled} flag to the standalone
 * {@code dcp-holder} library's {@code dcp.holder.enabled} property when the latter is not
 * explicitly configured.
 */
public class DcpHolderHostEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PROPERTY_SOURCE_NAME = "connectorDcpHolderDefaults";
    static final String DCP_HOLDER_ENABLED = "dcp.holder.enabled";

    /**
     * Adds a low-precedence default for {@code dcp.holder.enabled} derived from
     * {@code application.auth.dcp.enabled} when {@code dcp.holder.enabled} is not explicitly set.
     *
     * @param environment the environment to post-process
     * @param application the Spring application being started
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.containsProperty(DCP_HOLDER_ENABLED)) {
            return;
        }
        boolean dcpEnabled = AuthenticationModeResolver.isDcpEnabled(environment);
        environment.getPropertySources().addLast(
                new MapPropertySource(PROPERTY_SOURCE_NAME, Map.of(DCP_HOLDER_ENABLED, Boolean.toString(dcpEnabled))));
    }
}
