package it.eng.dcp.common.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configurable failed-login lockout settings for the standalone Issuer administration API.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "dcp.issuer.admin.lockout")
public class DcpIssuerAdminLockoutProperties {

    private int maxFailures = 5;
    private Duration failureWindow = Duration.ofMinutes(15);
    private Duration lockoutDuration = Duration.ofMinutes(15);
}
