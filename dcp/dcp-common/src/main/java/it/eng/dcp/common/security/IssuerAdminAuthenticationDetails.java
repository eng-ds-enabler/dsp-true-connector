package it.eng.dcp.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

record IssuerAdminAuthenticationDetails(String remoteAddress, boolean issuerAdminRequest) {

    private static final RequestMatcher ISSUER_ADMIN_PATHS =
            PathPatternRequestMatcher.withDefaults().matcher("/api/issuer/**");

    IssuerAdminAuthenticationDetails(HttpServletRequest request) {
        this(request.getRemoteAddr(), ISSUER_ADMIN_PATHS.matches(request));
    }
}
