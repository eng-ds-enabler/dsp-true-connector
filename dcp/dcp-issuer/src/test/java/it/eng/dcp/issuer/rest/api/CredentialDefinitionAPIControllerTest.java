package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.model.IssuedCredential;
import it.eng.dcp.issuer.service.CredentialDefinitionConflictException;
import it.eng.dcp.issuer.service.CredentialDefinitionService;
import jakarta.validation.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CredentialDefinitionAPIController}.
 */
@ExtendWith(MockitoExtension.class)
class CredentialDefinitionAPIControllerTest {

    @Mock
    private CredentialDefinitionService service;

    @InjectMocks
    private CredentialDefinitionAPIController controller;

    private static CredentialDefinitionService.CredentialDefinitionView sampleView(
            String id, CredentialDefinitionStatus status) {
        CredentialDefinition def = CredentialDefinition.Builder.newInstance()
                .id(id)
                .participantContextId("default")
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.org/schemas/membership.json")
                .offerReason("issuance")
                .profile(ProfileId.VC20_BSSL_JWT.getSpecAlias())
                .status(status)
                .defaultClaims(Map.of("membership", "EXTERNAL"))
                .claimRules(List.of(
                        new ClaimRule("membership", true, true, List.of("INTERNAL", "EXTERNAL", "OWNER"), null)))
                .build();
        return new CredentialDefinitionService.CredentialDefinitionView(
                def, 0L, 0L, 0L, 0L, status == CredentialDefinitionStatus.DRAFT,
                status == CredentialDefinitionStatus.DRAFT ? null : "Not draft",
                CredentialDefinitionService.DeleteAction.HARD_DELETE);
    }

    @Test
    @DisplayName("listCredentialDefinitions returns 200 with filtered list and 400 on invalid status")
    void listCredentialDefinitions_validAndInvalidStatus() {
        when(service.list(Optional.of(CredentialDefinitionStatus.ACTIVE)))
                .thenReturn(List.of(sampleView("urn:uuid:1", CredentialDefinitionStatus.ACTIVE)));

        ResponseEntity<?> ok = controller.listCredentialDefinitions("active");
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        @SuppressWarnings("unchecked")
        List<CredentialDefinitionAPIController.CredentialDefinitionResponse> body =
                (List<CredentialDefinitionAPIController.CredentialDefinitionResponse>) ok.getBody();
        assertNotNull(body);
        assertEquals(1, body.size());
        assertEquals("urn:uuid:1", body.get(0).id());

        ResponseEntity<?> bad = controller.listCredentialDefinitions("NOT_A_STATUS");
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        assertInstanceOf(DcpValidationErrorResponse.class, bad.getBody());
    }

    @Test
    @DisplayName("getCredentialDefinitionOptions returns 200 with supported options")
    void getCredentialDefinitionOptions_returns200() {
        when(service.getOptions()).thenReturn(new CredentialDefinitionService.CredentialOptions(
                List.of("vc20-bssl/jwt", "vc11-sl2021/jwt"), "vc20-bssl/jwt", List.of("did:web", "did:key")));

        ResponseEntity<CredentialDefinitionAPIController.CredentialOptionsResponse> response =
                controller.getCredentialDefinitionOptions();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("vc20-bssl/jwt", response.getBody().defaultProfile());
        assertEquals(List.of("did:web", "did:key"), response.getBody().bindingMethods());
    }

    @Test
    @DisplayName("getCredentialDefinitionById returns 200 when found and 404 when missing")
    void getCredentialDefinitionById_foundAndNotFound() {
        when(service.get("urn:uuid:1")).thenReturn(sampleView("urn:uuid:1", CredentialDefinitionStatus.DRAFT));
        when(service.get("missing")).thenThrow(new NoSuchElementException("Not found"));

        ResponseEntity<?> ok = controller.getCredentialDefinitionById("urn:uuid:1");
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertInstanceOf(CredentialDefinitionAPIController.CredentialDefinitionResponse.class, ok.getBody());

        ResponseEntity<?> notFound = controller.getCredentialDefinitionById("missing");
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertInstanceOf(DcpValidationErrorResponse.class, notFound.getBody());
    }

    @Test
    @DisplayName("listIssuedCredentialsForDefinition returns 200 when found and 404 when missing")
    void listIssuedCredentialsForDefinition_foundAndNotFound() {
        IssuedCredential issued = IssuedCredential.Builder.newInstance()
                .participantContextId("default")
                .credentialDefinitionId("urn:uuid:1")
                .credentialType("MembershipCredential")
                .requestId("req-1")
                .holderDid("did:web:holder.example.com")
                .statusListId("list-1")
                .statusListIndex(0)
                .build();
        when(service.listIssuedCredentials("urn:uuid:1")).thenReturn(List.of(issued));
        when(service.listIssuedCredentials("missing")).thenThrow(new NoSuchElementException("Not found"));

        ResponseEntity<?> ok = controller.listIssuedCredentialsForDefinition("urn:uuid:1");
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        @SuppressWarnings("unchecked")
        List<CredentialDefinitionAPIController.IssuedCredentialResponse> list =
                (List<CredentialDefinitionAPIController.IssuedCredentialResponse>) ok.getBody();
        assertNotNull(list);
        assertEquals(1, list.size());
        assertEquals("did:web:holder.example.com", list.get(0).holderDid());

        ResponseEntity<?> notFound = controller.listIssuedCredentialsForDefinition("missing");
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
    }

    @Test
    @DisplayName("createCredentialDefinition returns 201 with Location, 400 on validation error, 409 on conflict")
    void createCredentialDefinition_201_400_409() {
        CredentialDefinitionAPIController.CreateCredentialDefinitionRequest request =
                new CredentialDefinitionAPIController.CreateCredentialDefinitionRequest(
                        "urn:uuid:new-1", "MembershipCredential", "https://example.org/s.json", "issuance",
                        List.of("did:web"), "vc20-bssl/jwt", null, Map.of(), List.of());

        when(service.create(any()))
                .thenReturn(sampleView("urn:uuid:new-1", CredentialDefinitionStatus.DRAFT))
                .thenThrow(new ValidationException("credentialType is required"))
                .thenThrow(new CredentialDefinitionConflictException("Duplicate id"));

        ResponseEntity<?> created = controller.createCredentialDefinition(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertNotNull(created.getHeaders().getLocation());

        ResponseEntity<?> bad = controller.createCredentialDefinition(request);
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        assertInstanceOf(DcpValidationErrorResponse.class, bad.getBody());

        ResponseEntity<?> conflict = controller.createCredentialDefinition(request);
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertInstanceOf(DcpValidationErrorResponse.class, conflict.getBody());
    }

    @Test
    @DisplayName("updateCredentialDefinition returns 200, 400, 404, and 409")
    void updateCredentialDefinition_200_400_404_409() {
        CredentialDefinitionAPIController.UpdateCredentialDefinitionRequest request =
                new CredentialDefinitionAPIController.UpdateCredentialDefinitionRequest(
                        "MembershipCredential", "https://example.org/s.json", "reissue",
                        List.of("did:web"), "vc20-bssl/jwt", null, Map.of(), List.of());

        when(service.update(eq("urn:uuid:1"), any()))
                .thenReturn(sampleView("urn:uuid:1", CredentialDefinitionStatus.DRAFT));
        assertEquals(HttpStatus.OK, controller.updateCredentialDefinition("urn:uuid:1", request).getStatusCode());

        when(service.update(eq("bad"), any())).thenThrow(new ValidationException("invalid"));
        assertEquals(HttpStatus.BAD_REQUEST, controller.updateCredentialDefinition("bad", request).getStatusCode());

        when(service.update(eq("missing"), any())).thenThrow(new NoSuchElementException("missing"));
        assertEquals(HttpStatus.NOT_FOUND, controller.updateCredentialDefinition("missing", request).getStatusCode());

        when(service.update(eq("active"), any()))
                .thenThrow(new CredentialDefinitionConflictException("Deactivate first"));
        assertEquals(HttpStatus.CONFLICT, controller.updateCredentialDefinition("active", request).getStatusCode());
    }

    @Test
    @DisplayName("activate and deactivate return 200, 404, and 409")
    void activateAndDeactivate_200_404_409() {
        when(service.activate("urn:uuid:1")).thenReturn(sampleView("urn:uuid:1", CredentialDefinitionStatus.ACTIVE));
        when(service.activate("missing")).thenThrow(new NoSuchElementException("missing"));
        when(service.activate("revoked")).thenThrow(new CredentialDefinitionConflictException("revoked"));

        assertEquals(HttpStatus.OK, controller.activateCredentialDefinition("urn:uuid:1").getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.activateCredentialDefinition("missing").getStatusCode());
        assertEquals(HttpStatus.CONFLICT, controller.activateCredentialDefinition("revoked").getStatusCode());

        when(service.deactivate("urn:uuid:1")).thenReturn(sampleView("urn:uuid:1", CredentialDefinitionStatus.DRAFT));
        when(service.deactivate("missing")).thenThrow(new NoSuchElementException("missing"));
        when(service.deactivate("revoked")).thenThrow(new CredentialDefinitionConflictException("revoked"));

        assertEquals(HttpStatus.OK, controller.deactivateCredentialDefinition("urn:uuid:1").getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.deactivateCredentialDefinition("missing").getStatusCode());
        assertEquals(HttpStatus.CONFLICT, controller.deactivateCredentialDefinition("revoked").getStatusCode());
    }

    @Test
    @DisplayName("deleteOrRevoke returns 204 on hard delete, 200 with revokedCount on cascade revoke, 404, and 409")
    void deleteOrRevoke_204_200_404_409() {
        when(service.deleteOrRevoke("draft"))
                .thenReturn(new CredentialDefinitionService.DeleteResult(
                        CredentialDefinitionService.DeleteOutcome.HARD_DELETED, 0));
        ResponseEntity<?> hardDeleted = controller.deleteOrRevokeCredentialDefinition("draft");
        assertEquals(HttpStatus.NO_CONTENT, hardDeleted.getStatusCode());
        assertNull(hardDeleted.getBody());

        when(service.deleteOrRevoke("issued"))
                .thenReturn(new CredentialDefinitionService.DeleteResult(
                        CredentialDefinitionService.DeleteOutcome.REVOKED, 3));
        ResponseEntity<?> revoked = controller.deleteOrRevokeCredentialDefinition("issued");
        assertEquals(HttpStatus.OK, revoked.getStatusCode());
        CredentialDefinitionAPIController.DeleteCredentialDefinitionResponse body =
                assertInstanceOf(CredentialDefinitionAPIController.DeleteCredentialDefinitionResponse.class,
                        revoked.getBody());
        assertEquals("REVOKED", body.action());
        assertEquals(3, body.revokedCount());

        when(service.deleteOrRevoke("missing")).thenThrow(new NoSuchElementException("missing"));
        assertEquals(HttpStatus.NOT_FOUND, controller.deleteOrRevokeCredentialDefinition("missing").getStatusCode());

        when(service.deleteOrRevoke("open-req")).thenThrow(new CredentialDefinitionConflictException("open requests"));
        assertEquals(HttpStatus.CONFLICT, controller.deleteOrRevokeCredentialDefinition("open-req").getStatusCode());
    }
}
