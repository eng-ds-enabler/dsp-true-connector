package it.eng.dcp.common.security;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;

/**
 * Records failed and successful HTTP Basic authentications for the Issuer administration API.
 */
public final class IssuerAdminAuthenticationEventListener {

    private final IssuerAdminLoginThrottle throttle;

    IssuerAdminAuthenticationEventListener(IssuerAdminLoginThrottle throttle) {
        this.throttle = throttle;
    }

    /**
     * Adds a failed Basic authentication to the caller's lockout state.
     *
     * @param event the authentication failure
     */
    @EventListener
    public void onAuthenticationFailure(AbstractAuthenticationFailureEvent event) {
        update(event.getAuthentication(), false);
    }

    /**
     * Clears the caller's lockout state after successful authentication.
     *
     * @param event the successful authentication
     */
    @EventListener
    public void onAuthenticationSuccess(AuthenticationSuccessEvent event) {
        update(event.getAuthentication(), true);
    }

    private void update(Authentication authentication, boolean successful) {
        if (authentication.getDetails() instanceof IssuerAdminAuthenticationDetails details
                && details.issuerAdminRequest()) {
            String username = authentication.getName();
            String clientIp = details.remoteAddress();
            if (successful) {
                throttle.reset(username, clientIp);
            } else {
                throttle.recordFailure(username, clientIp);
            }
        }
    }
}
