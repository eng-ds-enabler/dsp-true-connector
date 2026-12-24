package it.eng.catalog.service;

import it.eng.catalog.exceptions.CatalogErrorAPIException;
import it.eng.catalog.exceptions.ResourceNotFoundAPIException;
import it.eng.catalog.model.Dataset;
import it.eng.catalog.repository.DatasetRepository;
import it.eng.tools.event.AuditEventType;
import it.eng.tools.model.Artifact;
import it.eng.tools.model.ArtifactType;
import it.eng.tools.repository.ArtifactRepository;
import it.eng.tools.s3.properties.S3Properties;
import it.eng.tools.s3.service.S3ClientService;
import it.eng.tools.s3.util.S3Utils;
import it.eng.tools.service.AuditEventPublisher;
import it.eng.tools.service.TenantBucketResolver;
import it.eng.tools.service.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class ArtifactService {

    private final ArtifactRepository artifactRepository;
    private final S3ClientService s3ClientService;
    private final S3Properties s3Properties;
    private final TenantBucketResolver tenantBucketResolver;
    private final AuditEventPublisher auditEventPublisher;
    private final DatasetRepository datasetRepository;

    public ArtifactService(ArtifactRepository artifactRepository, DatasetRepository datasetRepository, S3ClientService s3ClientService,
                           S3Properties s3Properties, TenantBucketResolver tenantBucketResolver,
                           AuditEventPublisher auditEventPublisher) {
        super();
        this.artifactRepository = artifactRepository;
        this.datasetRepository = datasetRepository;
        this.s3ClientService = s3ClientService;
        this.s3Properties = s3Properties;
        this.tenantBucketResolver = tenantBucketResolver;
        this.auditEventPublisher = auditEventPublisher;
    }

    /**
     * Returns the artifact with the given id, or all artifacts when no id is given.
     *
     * <p>When a tenant is set, only artifacts of that tenant's datasets are visible: {@link Artifact} has no
     * tenant of its own, and every artifact belongs to exactly one dataset.
     *
     * @param artifactId optional artifact id; may be {@code null} or blank
     * @return the matching artifact(s)
     * @throws ResourceNotFoundAPIException if an id is given but no (visible) artifact has it
     */
    public List<Artifact> getArtifacts(String artifactId) {
        String tenantId = TenantContextHolder.getTenantId();
        if (tenantId != null) {
            List<Artifact> tenantArtifacts = datasetRepository.findAllByTenantId(tenantId).stream()
                    .map(Dataset::getArtifact)
                    .filter(Objects::nonNull)
                    .toList();
            if (StringUtils.isNotBlank(artifactId)) {
                return tenantArtifacts.stream()
                        .filter(artifact -> artifactId.equals(artifact.getId()))
                        .findFirst()
                        .map(List::of)
                        .orElseThrow(() -> new ResourceNotFoundAPIException("Artifact with id " + artifactId + " not found"));
            }
            return tenantArtifacts;
        }
        if (StringUtils.isNotBlank(artifactId)) {
            Optional<Artifact> artifact = artifactRepository.findById(artifactId);
            if (artifact.isPresent()) {
                return List.of(artifact.get());
            } else {
                throw new ResourceNotFoundAPIException("Artifact with id " + artifactId + " not found");
            }
        }
        return artifactRepository.findAll();
    }

    /**
     * Uploads a file to the tenant's S3 bucket and stores the matching FILE artifact.
     *
     * @param fileId S3 object key for the file; the dataset id
     * @param file   the file to upload
     * @return the stored artifact
     * @throws CatalogErrorAPIException if no file is given or the upload fails
     */
    public Artifact uploadArtifact(String fileId, MultipartFile file) {
        if (file == null) {
            log.warn("Artifact and file not found");
            throw new CatalogErrorAPIException("Artifact and file not found");
        }
        storeFile(fileId, file);
        Artifact artifact = artifactRepository.save(Artifact.Builder.newInstance()
                .artifactType(ArtifactType.FILE)
                .value(fileId)
                .contentType(file.getContentType())
                .filename(file.getOriginalFilename())
                .build());
        log.info("Inserted Artifact {}", artifact.getFilename());
        auditEventPublisher.publishEvent(
                AuditEventType.ARTIFACT_UPLOADED, "Artifact uploaded", Map.of("artifactId", artifact.getId()));
        return artifact;
    }

    /**
     * Deletes the artifact document that a dataset update replaced.
     *
     * <p>The S3 object is not deleted: its key is the dataset id, so it already holds the replacement file.
     *
     * @param oldArtifact the replaced artifact
     */
    public void deleteArtifactAfterDatasetUpdate(Artifact oldArtifact) {
        log.info("Deleting artifact {}", oldArtifact.getId());
        artifactRepository.delete(oldArtifact);
        auditEventPublisher.publishEvent(
                AuditEventType.ARTIFACT_DELETED, "Artifact deleted", Map.of("artifactId", oldArtifact.getId()));
    }

    /**
     * Deletes the artifact and, on a best-effort basis, its S3 object.
     *
     * @param artifact the artifact to delete
     */
    public void deleteArtifact(Artifact artifact) {
        log.info("Deleting artifact {}", artifact.getId());
        try {
            s3ClientService.deleteFile(tenantBucketResolver.resolveBucketName(), artifact.getValue());
        } catch (Exception e) {
            log.warn("Error while deleting file from S3: {}", e.getMessage());
        }
        artifactRepository.delete(artifact);
        auditEventPublisher.publishEvent(
                AuditEventType.ARTIFACT_DELETED, "Artifact deleted", Map.of("artifactId", artifact.getId()));
    }

    private void storeFile(String fileId, MultipartFile file) {
        ContentDisposition contentDisposition = ContentDisposition.attachment()
                .filename(file.getOriginalFilename())
                .build();

        // Upload file to S3
        Map<String, String> destinationS3Properties = Map.of(
                S3Utils.OBJECT_KEY, fileId,
                S3Utils.BUCKET_NAME, tenantBucketResolver.resolveBucketName(),
                S3Utils.ENDPOINT_OVERRIDE, s3Properties.getEndpoint(),
                S3Utils.REGION, s3Properties.getRegion(),
                S3Utils.ACCESS_KEY, s3Properties.getAccessKey(),
                S3Utils.SECRET_KEY, s3Properties.getSecretKey()
        );
        try {
            s3ClientService.uploadFile(
                    file.getInputStream(),
                    destinationS3Properties,
                    file.getContentType(),
                    contentDisposition.toString()
            ).get();
        } catch (Exception e) {
            log.error("File storing aborted", e);
            throw new CatalogErrorAPIException("File storing aborted, " + e.getLocalizedMessage());
        }
        log.info("Stored file {} under id {}", file.getOriginalFilename(), fileId);
    }
}
