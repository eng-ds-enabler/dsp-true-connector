package it.eng.tools.usagecontrol;

/**
 * Explicit outcome of an internal agreement policy enforcement check.
 */
public enum PolicyEnforcementOutcome {

    /**
     * Policy evaluation explicitly allowed access.
     */
    ALLOW,

    /**
     * Policy evaluation explicitly denied access.
     */
    DENY
}
