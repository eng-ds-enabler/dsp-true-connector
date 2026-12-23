package it.eng.dcp.holder.rest.api;

import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.RequestParticipantContext;
import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.common.service.sts.SelfIssuedIdTokenService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.security.Principal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TokenGeneratorAPIControllerTest {

    @Mock
    private SelfIssuedIdTokenService tokenService;

    @Mock
    private RequestParticipantContext requestParticipantContext;

    @Mock
    private ParticipantContext participant;

    @Mock
    private HttpServletRequest request;

    @InjectMocks
    private TokenGeneratorAPIController controller;

    private final Principal principal = () -> "admin";

    @BeforeEach
    void setUp() {
        when(requestParticipantContext.requireForAdmin(request, principal)).thenReturn(participant);
    }

    @Test
    @DisplayName("Missing audience returns the generic bad-request error")
    void generateToken_missingAudience_returnsGenericError() {
        ResponseEntity<?> response = controller.generateToken(Map.of(), request, principal);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.BAD_REQUEST), response.getBody());
    }

    @Test
    @DisplayName("Token-generation failures do not expose exception details")
    void generateToken_failure_returnsGenericError() throws Exception {
        when(tokenService.createAndSignToken("did:web:verifier", null, participant))
                .thenThrow(new IllegalStateException("private signing detail"));

        ResponseEntity<?> response = controller.generateToken(Map.of("audienceDid", "did:web:verifier"), request, principal);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.INTERNAL_SERVER_ERROR), response.getBody());
    }

    @Test
    @DisplayName("Form token-generation failures do not expose exception details")
    void generateTokenFromForm_failure_returnsGenericError() throws Exception {
        when(tokenService.createStsCompatibleToken(
                eq("did:web:verifier"), eq(participant), any(String[].class)))
                .thenThrow(new IllegalStateException("private signing detail"));

        ResponseEntity<?> response = controller.generateTokenFromForm(
                "client_credentials", "client-1", "secret", "did:web:verifier", null, request, principal);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.INTERNAL_SERVER_ERROR), response.getBody());
    }

    @Test
    @DisplayName("Missing form audience returns a generic bad-request error")
    void generateTokenFromForm_missingAudience_returnsGenericError() {
        ResponseEntity<?> response = controller.generateTokenFromForm(
                "client_credentials", "client-1", "secret", null, null, request, principal);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.BAD_REQUEST), response.getBody());
    }
}
