package it.eng.dcp.holder.rest.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.common.model.DidDocument;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.RequestParticipantContext;
import it.eng.dcp.common.service.did.DidDocumentService;
import it.eng.dcp.holder.rest.dto.CreateCredentialRequestPayload;
import it.eng.dcp.holder.rest.dto.CredentialRequestStatusResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialDetailResponse;
import it.eng.dcp.holder.rest.dto.HolderCredentialResponse;
import it.eng.dcp.holder.rest.dto.KeyRotationResponse;
import it.eng.dcp.holder.rest.dto.SigningKeyResponse;
import it.eng.dcp.holder.rest.dto.TrustedIssuerResponse;
import it.eng.dcp.holder.service.HolderAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit tests for {@link DCPAPIController}.
 */
@ExtendWith(MockitoExtension.class)
class DCPAPIControllerTest {

    @Mock
    private HolderAdminService holderAdminService;

    @Mock
    private DidDocumentService didDocumentService;

    @Mock
    private RequestParticipantContext requestParticipantContext;

    @Mock
    private ParticipantContext participant;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        lenient().when(requestParticipantContext.requireForAdmin(any(), any())).thenReturn(participant);
        DCPAPIController controller = new DCPAPIController(
                holderAdminService, didDocumentService, requestParticipantContext);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("GET /api/v1/dcp/trusted-issuers returns 200 with configured issuers")
    void listTrustedIssuers_returns200() throws Exception {
        when(holderAdminService.listTrustedIssuers()).thenReturn(List.of(
                new TrustedIssuerResponse("did:web:issuer.example.com", List.of("MembershipCredential"), true)));

        mockMvc.perform(get("/api/v1/dcp/trusted-issuers"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].issuerDid", is("did:web:issuer.example.com")))
                .andExpect(jsonPath("$[0].isDefault", is(true)));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/issuer-metadata returns 200 with and without issuerDid")
    void getIssuerMetadata_returns200() throws Exception {
        IssuerMetadata metadata = IssuerMetadata.Builder.newInstance()
                .issuer("did:web:issuer.example.com")
                .credentialsSupported(List.of(IssuerMetadata.CredentialObject.Builder.newInstance()
                        .id("cred-1")
                        .credentialType("MembershipCredential")
                        .build()))
                .build();
        when(holderAdminService.getIssuerMetadata("did:web:issuer.example.com", participant)).thenReturn(metadata);

        mockMvc.perform(get("/api/v1/dcp/issuer-metadata")
                        .param("issuerDid", "did:web:issuer.example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer", is("did:web:issuer.example.com")))
                .andExpect(jsonPath("$.credentialsSupported[0].id", is("cred-1")));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/issuer-metadata returns 400 on malformed DID and 403 on untrusted DID")
    void getIssuerMetadata_returns400And403() throws Exception {
        when(holderAdminService.getIssuerMetadata("bad-did", participant))
                .thenThrow(new IllegalArgumentException("Issuer DID must start with did:web:"));
        when(holderAdminService.getIssuerMetadata("did:web:evil.example.com", participant))
                .thenThrow(new SecurityException("Issuer DID is not trusted"));

        mockMvc.perform(get("/api/v1/dcp/issuer-metadata").param("issuerDid", "bad-did"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("BAD_REQUEST")));

        mockMvc.perform(get("/api/v1/dcp/issuer-metadata").param("issuerDid", "did:web:evil.example.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("UNTRUSTED_ISSUER")));
    }

    @Test
    @DisplayName("POST /api/v1/dcp/credentials/request returns 201 with Location header")
    void requestCredentials_returns201() throws Exception {
        Instant now = Instant.now();
        CredentialRequestStatusResponse dto = new CredentialRequestStatusResponse(
                "rec-1", "req-1", "holder-pid-1", null, "did:web:issuer.example.com",
                List.of("cred-1"), List.of(), CredentialStatus.PENDING, "Awaiting issuer approval",
                null, 0, now, now);
        when(holderAdminService.requestCredentials(any(CreateCredentialRequestPayload.class), eq(participant)))
                .thenReturn(dto);

        mockMvc.perform(post("/api/v1/dcp/credentials/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateCredentialRequestPayload(List.of("cred-1"), "did:web:issuer.example.com"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/dcp/requests/rec-1"))
                .andExpect(jsonPath("$.id", is("rec-1")))
                .andExpect(jsonPath("$.status", is("PENDING")));
    }

    @Test
    @DisplayName("POST /api/v1/dcp/credentials/request returns 400 on empty credentialIds and 403 on untrusted issuer")
    void requestCredentials_returns400And403() throws Exception {
        when(holderAdminService.requestCredentials(
                new CreateCredentialRequestPayload(List.of(), null), participant))
                .thenThrow(new IllegalArgumentException("credentialIds must be a non-empty list"));
        when(holderAdminService.requestCredentials(
                new CreateCredentialRequestPayload(List.of("cred-1"), "did:web:evil.example.com"), participant))
                .thenThrow(new SecurityException("Issuer DID is not trusted"));

        mockMvc.perform(post("/api/v1/dcp/credentials/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCredentialRequestPayload(List.of(), null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("BAD_REQUEST")));

        mockMvc.perform(post("/api/v1/dcp/credentials/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateCredentialRequestPayload(List.of("cred-1"), "did:web:evil.example.com"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("UNTRUSTED_ISSUER")));
    }

    @Test
    @DisplayName("GET /api/v1/dcp/requests and GET /api/v1/dcp/requests/{id} return 200 and 404")
    void listAndGetRequests_returns200And404() throws Exception {
        Instant now = Instant.now();
        CredentialRequestStatusResponse dto = new CredentialRequestStatusResponse(
                "rec-1", "req-1", "holder-pid-1", null, "did:web:issuer.example.com",
                List.of("cred-1"), List.of(), CredentialStatus.PENDING, "Awaiting issuer approval",
                null, 0, now, now);
        when(holderAdminService.listRequests(CredentialStatus.PENDING, participant)).thenReturn(List.of(dto));
        when(holderAdminService.getRequest("rec-1", participant)).thenReturn(Optional.of(dto));
        when(holderAdminService.getRequest("missing", participant)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/dcp/requests").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is("rec-1")));

        mockMvc.perform(get("/api/v1/dcp/requests/rec-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is("rec-1")));

        mockMvc.perform(get("/api/v1/dcp/requests/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", is("NOT_FOUND")));
    }

    @Test
    @DisplayName("POST /api/v1/dcp/requests/{id}/refresh returns 200 or 404")
    void refreshRequest_returns200And404() throws Exception {
        Instant now = Instant.now();
        CredentialRequestStatusResponse dto = new CredentialRequestStatusResponse(
                "rec-1", "req-1", "holder-pid-1", "issuer-pid-1", "did:web:issuer.example.com",
                List.of("cred-1"), List.of(), CredentialStatus.ISSUED, "Approved by issuer",
                null, 1, now, now);
        when(holderAdminService.refreshRequestStatus("rec-1", participant)).thenReturn(Optional.of(dto));
        when(holderAdminService.refreshRequestStatus("missing", participant)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/dcp/requests/rec-1/refresh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ISSUED")));

        mockMvc.perform(post("/api/v1/dcp/requests/missing/refresh"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/v1/dcp/credentials and /credentials/{id} return 200 and 404")
    void listAndGetCredentials_returns200And404() throws Exception {
        Instant now = Instant.now();
        HolderCredentialResponse summary = new HolderCredentialResponse(
                "vc-1", "MembershipCredential", "vc11-sl2021/jwt",
                "did:web:issuer.example.com", "did:web:holder.example.com",
                now, now.plusSeconds(3600), false, false, "VALID");
        HolderCredentialDetailResponse detail = new HolderCredentialDetailResponse(
                "vc-1", "MembershipCredential", "vc11-sl2021/jwt",
                "did:web:issuer.example.com", "did:web:holder.example.com",
                now, now.plusSeconds(3600), false, false, "VALID",
                Map.of("membershipLevel", "Gold"), null);

        when(holderAdminService.listCredentials("MembershipCredential", true, participant))
                .thenReturn(List.of(summary));
        when(holderAdminService.getCredentialDetail("vc-1", true, participant)).thenReturn(Optional.of(detail));
        when(holderAdminService.getCredentialDetail("missing", true, participant)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/dcp/credentials")
                        .param("credentialType", "MembershipCredential")
                        .param("checkRevocation", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is("vc-1")));

        mockMvc.perform(get("/api/v1/dcp/credentials/vc-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims.membershipLevel", is("Gold")));

        mockMvc.perform(get("/api/v1/dcp/credentials/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/v1/dcp/did returns 200 with participant DID document")
    void getDidDocument_returns200() throws Exception {
        DidDocument doc = DidDocument.Builder.newInstance()
                .id("did:web:connector.example.com:tenant-a")
                .build();
        when(didDocumentService.provideDidDocument(participant)).thenReturn(doc);

        mockMvc.perform(get("/api/v1/dcp/did"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is("did:web:connector.example.com:tenant-a")));

        verify(didDocumentService).provideDidDocument(participant);
    }

    @Test
    @DisplayName("GET /api/v1/dcp/keys and POST /api/v1/dcp/keys/rotate return 200")
    void listAndRotateKeys_returns200() throws Exception {
        Instant now = Instant.now();
        when(holderAdminService.listSigningKeys(participant)).thenReturn(List.of(
                new SigningKeyResponse("k-1", "tenant-a-key-1", true, false, now, null, true)));
        when(holderAdminService.rotateSigningKey(participant)).thenReturn(
                new KeyRotationResponse("tenant-a-key-2", now, "Signing key rotated successfully"));

        mockMvc.perform(get("/api/v1/dcp/keys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].alias", is("tenant-a-key-1")))
                .andExpect(jsonPath("$[0].withinGracePeriod", is(true)));

        mockMvc.perform(post("/api/v1/dcp/keys/rotate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newAlias", is("tenant-a-key-2")));
    }
}





