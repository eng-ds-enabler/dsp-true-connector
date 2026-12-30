package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.model.KeyMetadata;
import it.eng.dcp.common.repository.KeyMetadataRepository;
import it.eng.dcp.issuer.service.IssuerIdentity;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * REST API controller to inspect and rotate the signing keys of the Issuer.
 */
@RestController
@RequestMapping("/api/issuer/key")
public class IssuerKeyRotationAPIController {
    private final IssuerIdentity issuerIdentity;
    private final KeyMetadataRepository keyMetadataRepository;

    /**
     * Constructor.
     *
     * @param issuerIdentity the single Issuer identity, which rotates its key
     * @param keyMetadataRepository repository for reading persisted signing key metadata
     */
    public IssuerKeyRotationAPIController(
            IssuerIdentity issuerIdentity,
            KeyMetadataRepository keyMetadataRepository) {
        this.issuerIdentity = issuerIdentity;
        this.keyMetadataRepository = keyMetadataRepository;
    }

    /**
     * Lists signing key metadata records for the Issuer ordered newest first.
     *
     * @return 200 with active and archived signing key metadata
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<SigningKeyResponse>> listKeys() {
        issuerIdentity.signingKey();
        List<SigningKeyResponse> keys = keyMetadataRepository
                .findByParticipantContextIdOrderByCreatedAtDesc(issuerIdentity.participant().id())
                .stream()
                .map(SigningKeyResponse::from)
                .toList();
        return ResponseEntity.ok(keys);
    }

    /**
     * Rotates the signing key of the Issuer.
     *
     * @return the alias of the new key
     */
    @PostMapping("/rotate")
    public ResponseEntity<String> rotateKey() {
        String alias = issuerIdentity.rotateKey();
        return ResponseEntity.ok("Key rotated. New alias: " + alias);
    }

    /**
     * Administrative view of a signing key metadata record.
     *
     * @param id metadata record identifier
     * @param alias keystore alias of the signing key
     * @param active whether this key is currently active for signing
     * @param archived whether this key has been retired
     * @param createdAt timestamp when the key was created
     * @param archivedAt timestamp when the key was retired, or null
     */
    public record SigningKeyResponse(
            String id,
            String alias,
            boolean active,
            boolean archived,
            Instant createdAt,
            Instant archivedAt) {

        /**
         * Maps a persisted {@link KeyMetadata} record to its administrative response DTO.
         *
         * @param metadata the persisted key metadata
         * @return the signing key response DTO
         */
        public static SigningKeyResponse from(KeyMetadata metadata) {
            return new SigningKeyResponse(
                    metadata.getId(),
                    metadata.getAlias(),
                    metadata.isActive(),
                    metadata.isArchived(),
                    metadata.getCreatedAt(),
                    metadata.getArchivedAt());
        }
    }
}
