package it.eng.dcp.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.www.BasicAuthenticationConverter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

final class IssuerAdminLoginThrottleFilter extends OncePerRequestFilter {

    private static final RequestMatcher ISSUER_ADMIN_PATHS =
            PathPatternRequestMatcher.withDefaults().matcher("/api/issuer/**");

    private final IssuerAdminLoginThrottle throttle;
    private final BasicAuthenticationConverter authenticationConverter = new BasicAuthenticationConverter();

    IssuerAdminLoginThrottleFilter(IssuerAdminLoginThrottle throttle) {
        this.throttle = throttle;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ISSUER_ADMIN_PATHS.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        UsernamePasswordAuthenticationToken authentication = toBasicAuthentication(request);
        if (authentication != null && throttle.isLockedOut(authentication.getName(), request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            return;
        }
        filterChain.doFilter(request, response);
    }

    private UsernamePasswordAuthenticationToken toBasicAuthentication(HttpServletRequest request) {
        try {
            return authenticationConverter.convert(request);
        } catch (AuthenticationException exception) {
            return null;
        }
    }
}
