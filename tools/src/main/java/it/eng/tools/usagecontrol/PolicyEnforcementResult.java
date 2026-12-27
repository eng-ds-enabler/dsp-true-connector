package it.eng.tools.usagecontrol;

import java.util.Objects;

/**
 * Structured payload returned by the internal agreement enforcement endpoint.
 *
 * <p>Carries an explicit {@link PolicyEnforcementOutcome} so callers can distinguish
 * policy {@code ALLOW}/{@code DENY} decisions from transport or service failures
 * without inspecting error text.
 *
 * @param outcome explicit policy decision outcome
 * @param message human-readable explanation of the decision
 */
public record PolicyEnforcementResult(PolicyEnforcementOutcome outcome, String message) {

    /**
     * Validates that {@code outcome} is non-null.
     *
     * @param outcome explicit policy decision outcome
     * @param message human-readable explanation of the decision
     */
    public PolicyEnforcementResult {
        Objects.requireNonNull(outcome, "outcome must not be null");
    }

    /**
     * Creates an {@link PolicyEnforcementOutcome#ALLOW} result.
     *
     * @param message human-readable explanation of the allow decision
     * @return an allow result
     */
    public static PolicyEnforcementResult allow(String message) {
        return new PolicyEnforcementResult(PolicyEnforcementOutcome.ALLOW, message);
    }

    /**
     * Creates a {@link PolicyEnforcementOutcome#DENY} result.
     *
     * @param message human-readable explanation of the deny decision
     * @return a deny result
     */
    public static PolicyEnforcementResult deny(String message) {
        return new PolicyEnforcementResult(PolicyEnforcementOutcome.DENY, message);
    }
}
