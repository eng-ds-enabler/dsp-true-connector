package it.eng.dcp.issuer.model;

import jakarta.validation.ValidationException;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Validation and override rule for a single credential subject claim in a {@link CredentialDefinition}.
 *
 * @param name claim property name (must be non-blank and must not be the reserved {@code id} key)
 * @param required whether the claim must be present when issuing a credential
 * @param overridable whether an operator may supply or override the claim value at approval time
 * @param allowedValues optional list of permitted claim values (empty means unrestricted)
 * @param pattern optional regular expression pattern that string claim values must match
 */
public record ClaimRule(
        String name,
        boolean required,
        boolean overridable,
        List<String> allowedValues,
        String pattern) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String RESERVED_CLAIM_ID = "id";

    /**
     * Validates the claim rule and normalizes optional fields.
     */
    public ClaimRule {
        if (name == null || name.isBlank()) {
            throw new ValidationException("ClaimRule - name is required");
        }
        name = name.trim();
        if (RESERVED_CLAIM_ID.equals(name)) {
            throw new ValidationException("ClaimRule - 'id' is a reserved claim key");
        }
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
        if (pattern != null) {
            if (pattern.isBlank()) {
                pattern = null;
            } else {
                try {
                    Pattern.compile(pattern);
                } catch (PatternSyntaxException ex) {
                    throw new ValidationException(
                            "ClaimRule - invalid regex pattern for claim '" + name + "': " + ex.getDescription());
                }
            }
        }
    }
}
