package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditEventType;
import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.common.response.DcpErrorResponse;
import it.eng.dcp.issuer.model.StatusList;
import it.eng.dcp.issuer.rest.DcpIssuerExceptionHandler;
import it.eng.dcp.issuer.service.IssuerService;
import it.eng.dcp.issuer.service.api.IssuerAPIService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class IssuerAPIControllerTest {

    @Mock
    private IssuerAPIService issuerAPIService;

    @InjectMocks
    private IssuerAPIController controller;

    @Test
    @DisplayName("Current user returns authenticated username and sorted authorities")
    void currentUser_authenticated_returnsProfile() {
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                "issuer-admin",
                "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("DCP_ISSUER_ADMIN")));

        ResponseEntity<IssuerAPIController.AdminUserProfile> response = controller.currentUser(authentication);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(
                new IssuerAPIController.AdminUserProfile("issuer-admin", List.of("DCP_ISSUER_ADMIN", "ROLE_USER")),
                response.getBody());
    }

    @Test
    @DisplayName("Listing credential requests returns mapped DTOs with optional status filter")
    void listRequests_withAndWithoutStatus_returnsMappedDtos() {
        CredentialRequest request = CredentialRequest.Builder.newInstance()
                .id("req-1")
                .participantContextId("issuer")
                .issuerPid("req-1")
                .holderPid("holder-pid-1")
                .holderDid("did:web:holder.example")
                .credentialIds(List.of("urn:uuid:cred-1"))
                .status(CredentialStatus.RECEIVED)
                .build();
        when(issuerAPIService.listCredentialRequests(Optional.empty())).thenReturn(List.of(request));
        when(issuerAPIService.listCredentialRequests(Optional.of(CredentialStatus.RECEIVED)))
                .thenReturn(List.of(request));

        ResponseEntity<?> allResponse = controller.listRequests(null);
        ResponseEntity<?> filteredResponse = controller.listRequests("received");

        assertEquals(HttpStatus.OK, allResponse.getStatusCode());
        assertEquals(HttpStatus.OK, filteredResponse.getStatusCode());
        @SuppressWarnings("unchecked")
        List<IssuerAPIController.CredentialRequestResponse> items =
                (List<IssuerAPIController.CredentialRequestResponse>) filteredResponse.getBody();
        assertEquals(1, items.size());
        assertEquals("req-1", items.getFirst().issuerPid());
        assertEquals("RECEIVED", items.getFirst().status());
    }

    @Test
    @DisplayName("Listing credential requests rejects an invalid status filter with 400")
    void listRequests_invalidStatus_returnsBadRequest() {
        ResponseEntity<?> response = controller.listRequests("UNKNOWN_STATE");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.BAD_REQUEST), response.getBody());
    }

    @Test
    @DisplayName("Getting a credential request by ID returns 200 when found and 404 when missing")
    void getRequestById_foundAndMissing_returnsExpectedStatus() {
        CredentialRequest request = CredentialRequest.Builder.newInstance()
                .id("req-2")
                .participantContextId("issuer")
                .issuerPid("req-2")
                .holderPid("holder-pid-2")
                .holderDid("did:web:holder.example")
                .credentialIds(List.of("urn:uuid:cred-2"))
                .status(CredentialStatus.ISSUED)
                .build();
        when(issuerAPIService.getCredentialRequest("req-2")).thenReturn(Optional.of(request));
        when(issuerAPIService.getCredentialRequest("missing")).thenReturn(Optional.empty());

        ResponseEntity<?> found = controller.getRequestById("req-2");
        ResponseEntity<?> missing = controller.getRequestById("missing");

        assertEquals(HttpStatus.OK, found.getStatusCode());
        IssuerAPIController.CredentialRequestResponse dto =
                (IssuerAPIController.CredentialRequestResponse) found.getBody();
        assertEquals("req-2", dto.issuerPid());
        assertEquals("ISSUED", dto.status());
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.NOT_FOUND), missing.getBody());
    }

    @Test
    @DisplayName("Listing and fetching status lists return allocated counts and revoked indices")
    void statusLists_listAndGet_returnsAllocatedAndRevokedCounts() {
        StatusList list = StatusList.Builder.newInstance()
                .id("list-1")
                .participantContextId("issuer")
                .url("http://localhost:8084/issuer/status/list-1")
                .issuerDid("did:web:localhost%3A8084:issuer")
                .statusPurpose("revocation")
                .profile(ProfileId.VC11_SL2021_JWT)
                .size(16)
                .build();
        list.allocateIndex();
        int revokedIndex = list.allocateIndex();
        list.setBit(revokedIndex);

        when(issuerAPIService.listStatusLists()).thenReturn(List.of(list));
        when(issuerAPIService.getStatusList("list-1")).thenReturn(Optional.of(list));
        when(issuerAPIService.getStatusList("missing")).thenReturn(Optional.empty());

        ResponseEntity<List<IssuerAPIController.StatusListSummaryResponse>> summaries = controller.listStatusLists();
        ResponseEntity<?> detail = controller.getStatusListById("list-1");
        ResponseEntity<?> missing = controller.getStatusListById("missing");

        assertEquals(HttpStatus.OK, summaries.getStatusCode());
        assertEquals(1, summaries.getBody().size());
        assertEquals(2, summaries.getBody().getFirst().allocatedCount());
        assertEquals(1, summaries.getBody().getFirst().revokedCount());

        assertEquals(HttpStatus.OK, detail.getStatusCode());
        IssuerAPIController.StatusListDetailResponse detailBody =
                (IssuerAPIController.StatusListDetailResponse) detail.getBody();
        assertEquals(List.of(1), detailBody.revokedIndices());
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
    }

    @Test
    @DisplayName("Admin metadata and audit endpoints return expected DTOs and reject invalid eventType")
    void metadataAndAudit_returnExpectedResponses() {
        IssuerMetadata metadata = IssuerMetadata.Builder.newInstance()
                .issuer("did:web:localhost%3A8084:issuer")
                .credentialsSupported(List.of())
                .build();
        DcpAuditEvent event = DcpAuditEvent.Builder.newInstance()
                .participantContextId("issuer")
                .eventType(DcpAuditEventType.CREDENTIAL_APPROVED)
                .description("Approved request")
                .source("issuer")
                .requestId("req-1")
                .build();
        when(issuerAPIService.getIssuerMetadata()).thenReturn(metadata);
        when(issuerAPIService.listAuditEvents(Optional.empty())).thenReturn(List.of(event));
        when(issuerAPIService.listAuditEvents(Optional.of(DcpAuditEventType.CREDENTIAL_APPROVED)))
                .thenReturn(List.of(event));

        ResponseEntity<IssuerMetadata> metaResponse = controller.getIssuerMetadata();
        ResponseEntity<?> auditAll = controller.listAuditEvents(null);
        ResponseEntity<?> auditFiltered = controller.listAuditEvents("credential_approved");
        ResponseEntity<?> auditInvalid = controller.listAuditEvents("NOT_A_TYPE");

        assertEquals(HttpStatus.OK, metaResponse.getStatusCode());
        assertEquals("did:web:localhost%3A8084:issuer", metaResponse.getBody().getIssuer());
        assertEquals(HttpStatus.OK, auditAll.getStatusCode());
        assertEquals(HttpStatus.OK, auditFiltered.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, auditInvalid.getStatusCode());
    }

    @Test
    @DisplayName("Approval success is serialized as JSON")
    void approveRequest_success_returnsJson() throws Exception {
        when(issuerAPIService.approveAndDeliverCredentials(eq("request-1"), isNull(), isNull(), isNull()))
                .thenReturn(new IssuerService.ApprovalResult(true, 1, List.of("MembershipCredential")));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new DcpIssuerExceptionHandler())
                .build();

        mockMvc.perform(post("/api/issuer/requests/request-1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("ISSUED"));
    }

    @Test
    @DisplayName("Approval success is a JSON object")
    void approveRequest_success_returnsJsonStatus() {
        when(issuerAPIService.approveAndDeliverCredentials(eq("request-1"), isNull(), isNull(), isNull()))
                .thenReturn(new IssuerService.ApprovalResult(true, 1, List.of("MembershipCredential")));

        ResponseEntity<?> response = controller.approveRequest("request-1", null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of("status", "ISSUED"), response.getBody());
    }

    @Test
    @DisplayName("Approval failure does not expose exception details")
    void approveRequest_failure_returnsGenericError() {
        when(issuerAPIService.approveAndDeliverCredentials(eq("request-1"), isNull(), isNull(), isNull()))
                .thenThrow(new IllegalStateException("private database detail"));

        ResponseEntity<?> response = controller.approveRequest("request-1", null);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.INTERNAL_SERVER_ERROR), response.getBody());
    }

    @Test
    @DisplayName("An unknown approval request returns generic not-found")
    void approveRequest_unknownRequest_returnsGenericError() {
        when(issuerAPIService.approveAndDeliverCredentials(eq("unknown"), isNull(), isNull(), isNull()))
                .thenThrow(new NoSuchElementException("private request detail"));

        ResponseEntity<?> response = controller.approveRequest("unknown", null);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.NOT_FOUND), response.getBody());
    }

    @Test
    @DisplayName("Rejection success is a JSON object")
    void rejectRequest_success_returnsJsonStatus() {
        when(issuerAPIService.rejectCredentialRequest("request-1", "invalid")).thenReturn(true);

        ResponseEntity<?> response = controller.rejectRequest("request-1", Map.of("reason", "invalid"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of("status", "REJECTED"), response.getBody());
    }

    @Test
    @DisplayName("Rejection with a missing reason returns a generic bad-request error")
    void rejectRequest_missingReason_returnsGenericError() {
        ResponseEntity<?> response = controller.rejectRequest("request-1", null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.BAD_REQUEST), response.getBody());
    }

    @Test
    @DisplayName("An unknown rejection request returns generic not-found")
    void rejectRequest_unknownRequest_returnsGenericError() {
        when(issuerAPIService.rejectCredentialRequest("unknown", "invalid"))
                .thenThrow(new NoSuchElementException("private request detail"));

        ResponseEntity<?> response = controller.rejectRequest("unknown", Map.of("reason", "invalid"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(DcpErrorResponse.from(HttpStatus.NOT_FOUND), response.getBody());
    }

    @Test
    @DisplayName("Revocation success reports whether the entry changed")
    void revokeStatusEntry_success_returnsJsonStatus() {
        when(issuerAPIService.revokeStatusEntry("list-1", 1)).thenReturn(true);
        when(issuerAPIService.revokeStatusEntry("list-1", 2)).thenReturn(false);

        ResponseEntity<?> revokedResponse = controller.revokeStatusEntry("list-1", 1);
        ResponseEntity<?> alreadyRevokedResponse = controller.revokeStatusEntry("list-1", 2);

        assertEquals(Map.of("status", "REVOKED"), revokedResponse.getBody());
        assertEquals(Map.of("status", "ALREADY_REVOKED"), alreadyRevokedResponse.getBody());
    }

    @Test
    @DisplayName("Revocation errors use generic JSON responses")
    void revokeStatusEntry_failure_returnsGenericError() {
        when(issuerAPIService.revokeStatusEntry("unknown", 1))
                .thenThrow(new NoSuchElementException("private list detail"));
        when(issuerAPIService.revokeStatusEntry("list-1", -1))
                .thenThrow(new IllegalArgumentException("private index detail"));

        ResponseEntity<?> notFoundResponse = controller.revokeStatusEntry("unknown", 1);
        ResponseEntity<?> badRequestResponse = controller.revokeStatusEntry("list-1", -1);

        assertEquals(DcpErrorResponse.from(HttpStatus.NOT_FOUND), notFoundResponse.getBody());
        assertEquals(DcpErrorResponse.from(HttpStatus.BAD_REQUEST), badRequestResponse.getBody());
    }

    @Test
    @DisplayName("Malformed admin API JSON uses the generic error shape")
    void approveRequest_malformedJson_returnsGenericError() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new DcpIssuerExceptionHandler())
                .build();

        mockMvc.perform(post("/api/issuer/requests/request-1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.message").value("Bad Request"));
    }
}
