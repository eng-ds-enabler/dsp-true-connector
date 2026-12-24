package it.eng.dcp.holder.rest;

import com.nimbusds.jwt.JWTClaimsSet;
import it.eng.dcp.common.model.PresentationQueryMessage;
import it.eng.dcp.common.model.PresentationResponseMessage;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.RequestParticipantContext;
import it.eng.dcp.common.participant.ParticipantNotFoundException;
import it.eng.dcp.holder.service.HolderService;
import it.eng.dcp.holder.service.PresentationQueryAuthorization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests the presentation query endpoint of {@link DcpController} (DCP v1.0.1 §5.3.1, §5.4.1).
 */
@ExtendWith(MockitoExtension.class)
class DcpControllerTest {

    private static final String QUERY_PATH = "/dcp/presentations/query";
    private static final String CREDENTIALS_PATH = "/dcp/credentials";
    private static final String CREDENTIAL_MESSAGE = """
            {"issuerPid":"issuer-request","status":"ISSUED","credentials":[]}
            """;
    private static final String VERIFIER_DID = "did:web:verifier.example";
    private static final String PARTICIPANT_ID = "tenant-a";
    private static final String HOLDER_DID = "did:web:holder.example";
    private static final String QUERY_BODY = """
            {"@context":["https://w3id.org/dspace-dcp/v1.0/dcp.jsonld"],
             "type":"PresentationQueryMessage",
             "scope":["org.eclipse.dspace.dcp.vc.type:MembershipCredential"]}
            """;

    @Mock
    private HolderService holderService;

    @Mock
    private RequestParticipantContext requestParticipantContext;

    @Mock
    private ParticipantContext participant;

    @InjectMocks
    private DcpController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        lenient().when(requestParticipantContext.require(any())).thenReturn(participant);
        lenient().when(participant.id()).thenReturn(PARTICIPANT_ID);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new DcpHolderExceptionHandler(), new HostWideProblemDetailExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("No Authorization header gets 401")
    void queryPresentations_missingAuthorization_401() throws Exception {
        mockMvc.perform(post(QUERY_PATH).contentType(MediaType.APPLICATION_JSON).content(QUERY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing Authorization header"));
        verify(holderService, never()).authorizePresentationQuery(anyString(), any());
    }

    @Test
    @DisplayName("A Self-Issued ID Token without an access token gets 401 (#407 Q2)")
    void queryPresentations_missingAccessToken_401() throws Exception {
        when(holderService.authorizePresentationQuery("id-token", participant))
                .thenThrow(new SecurityException("Self-Issued ID Token carries no access token in its 'token' claim"));

        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUERY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"))
                .andExpect(jsonPath("$.message").value("Presentation query authentication failed"))
                .andExpect(content().string(not(containsString("no access token"))));
        verify(holderService, never()).createPresentation(any(), any(), any());
    }

    @Test
    @DisplayName("A foreign access token gets 401")
    void queryPresentations_foreignAccessToken_401() throws Exception {
        when(holderService.authorizePresentationQuery("id-token", participant))
                .thenThrow(new SecurityException("Access token was not issued by this Credential Service's holder"));

        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUERY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"))
                .andExpect(jsonPath("$.message").value("Presentation query authentication failed"))
                .andExpect(content().string(not(containsString("not issued by"))));
        verify(holderService, never()).createPresentation(any(), any(), any());
    }

    @Test
    @DisplayName("A valid query is rate limited per participant and Verifier DID and answered with 200")
    void queryPresentations_valid_200() throws Exception {
        PresentationQueryAuthorization authorization = new PresentationQueryAuthorization(
                VERIFIER_DID, HOLDER_DID,
                new JWTClaimsSet.Builder().subject(HOLDER_DID).claim("scope", List.of("MembershipCredential")).build());
        when(holderService.authorizePresentationQuery("id-token", participant)).thenReturn(authorization);
        when(holderService.checkRateLimit(PARTICIPANT_ID, VERIFIER_DID)).thenReturn(true);
        when(holderService.createPresentation(any(PresentationQueryMessage.class), any(PresentationQueryAuthorization.class), eq(participant)))
                .thenReturn(PresentationResponseMessage.Builder.newInstance().presentation(List.of()).build());

        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUERY_BODY))
                .andExpect(status().isOk());
        verify(holderService).checkRateLimit(PARTICIPANT_ID, VERIFIER_DID);
    }

    @Test
    @DisplayName("An unexpected error returns a generic JSON error response")
    void queryPresentations_unexpectedFailure_returnsGenericError() throws Exception {
        PresentationQueryAuthorization authorization = new PresentationQueryAuthorization(
                VERIFIER_DID, HOLDER_DID,
                new JWTClaimsSet.Builder().subject(HOLDER_DID).claim("scope", List.of("MembershipCredential")).build());
        when(holderService.authorizePresentationQuery("id-token", participant)).thenReturn(authorization);
        when(holderService.checkRateLimit(PARTICIPANT_ID, VERIFIER_DID)).thenReturn(true);
        when(holderService.createPresentation(any(PresentationQueryMessage.class),
                any(PresentationQueryAuthorization.class), eq(participant)))
                .thenThrow(new IllegalStateException("internal database detail"));

        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUERY_BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("internal_server_error"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(content().string(not(containsString("internal database detail"))));
    }

    @Test
    @DisplayName("A credential message without a Holder access token gets 401 before processing")
    void receiveCredentials_missingAccessToken_401() throws Exception {
        when(holderService.authorizeIssuer("id-token", participant))
                .thenThrow(new SecurityException("Self-Issued ID Token carries no access token in its 'token' claim"));

        mockMvc.perform(post(CREDENTIALS_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREDENTIAL_MESSAGE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
        verify(holderService, never()).processIssuedCredentials(any(), anyString(), any());
        verify(holderService, never()).processRejectedCredentials(any(), any());
    }

    @Test
    @DisplayName("A credential message with an invalid Holder access token gets 401 before processing")
    void receiveCredentials_invalidAccessToken_401() throws Exception {
        when(holderService.authorizeIssuer("id-token", participant))
                .thenThrow(new SecurityException("Holder access token is invalid"));

        mockMvc.perform(post(CREDENTIALS_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREDENTIAL_MESSAGE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
        verify(holderService, never()).processIssuedCredentials(any(), anyString(), any());
        verify(holderService, never()).processRejectedCredentials(any(), any());
    }

    @Test
    @DisplayName("An unsupported credential status is not echoed in the error")
    void receiveCredentials_unknownStatus_returnsGenericBadRequest() throws Exception {
        when(holderService.authorizeIssuer("id-token", participant)).thenReturn("did:web:issuer.example");

        mockMvc.perform(post(CREDENTIALS_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREDENTIAL_MESSAGE.replace("ISSUED", "private-status")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.message").value("Credential message status is unsupported"))
                .andExpect(content().string(not(containsString("private-status"))));
    }

    @Test
    @DisplayName("An unknown participant gets 404 before any token validation")
    void queryPresentations_unknownParticipant_404() throws Exception {
        when(requestParticipantContext.require(any())).thenThrow(new ParticipantNotFoundException("unknown"));

        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUERY_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"))
                .andExpect(content().string(not(containsString("unknown"))));
        verifyNoInteractions(holderService);
    }

    @Test
    @DisplayName("Malformed request JSON returns a generic JSON error")
    void malformedRequest_returnsGenericBadRequest() throws Exception {
        mockMvc.perform(post(QUERY_PATH)
                        .header("Authorization", "Bearer id-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.message").value("Bad Request"));
    }

    /** Test double for an unscoped host advice that returns Spring's default ProblemDetail body. */
    @ControllerAdvice
    static class HostWideProblemDetailExceptionHandler extends ResponseEntityExceptionHandler {
    }
}
