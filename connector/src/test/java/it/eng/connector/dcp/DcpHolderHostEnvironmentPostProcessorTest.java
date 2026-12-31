package it.eng.connector.dcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DcpHolderHostEnvironmentPostProcessorTest {

    private final DcpHolderHostEnvironmentPostProcessor processor = new DcpHolderHostEnvironmentPostProcessor();

    @Test
    @DisplayName("sets dcp.holder.enabled=false when application.auth.dcp.enabled is unset or false")
    void postProcessEnvironment_defaultsToFalseWhenDcpDisabled() {
        MockEnvironment env = new MockEnvironment();

        processor.postProcessEnvironment(env, new SpringApplication());

        assertEquals("false", env.getProperty(DcpHolderHostEnvironmentPostProcessor.DCP_HOLDER_ENABLED));
    }

    @Test
    @DisplayName("sets dcp.holder.enabled=true when application.auth.dcp.enabled is true")
    void postProcessEnvironment_defaultsToTrueWhenDcpEnabled() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("application.auth.dcp.enabled", "true");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertEquals("true", env.getProperty(DcpHolderHostEnvironmentPostProcessor.DCP_HOLDER_ENABLED));
    }

    @Test
    @DisplayName("preserves explicit dcp.holder.enabled property without overriding")
    void postProcessEnvironment_respectsExplicitOverride() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("application.auth.dcp.enabled", "true")
                .withProperty(DcpHolderHostEnvironmentPostProcessor.DCP_HOLDER_ENABLED, "false");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertEquals("false", env.getProperty(DcpHolderHostEnvironmentPostProcessor.DCP_HOLDER_ENABLED));
    }
}
