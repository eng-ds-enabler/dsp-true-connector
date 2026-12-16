package it.eng.dcp.common.migration;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Updates;
import com.mongodb.client.result.UpdateResult;
import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditProperties;
import it.eng.dcp.common.config.DcpProperties;
import it.eng.dcp.common.participant.ParticipantContext;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Migrates legacy DCP records and creates participant-leading indexes at startup.
 */
@Slf4j
@Component
public class ParticipantContextMigration {

    private static final String PARTICIPANT = "participantContextId";

    /** DCP collections keyed by {@code participantContextId}, used by the default-tenant re-key step. */
    private static final List<String> PARTICIPANT_SCOPED_COLLECTIONS = List.of(
            "credential_requests", "key_metadata", "verifiable_credentials",
            "credential_status_records", "status_lists");

    private final MongoTemplate mongoTemplate;
    private final DcpAuditProperties auditProperties;
    private final DcpProperties dcpProperties;

    /**
     * Creates the migration.
     *
     * @param mongoTemplate the MongoDB access
     * @param auditProperties the audit collection configuration
     * @param dcpProperties the DCP configuration, including the optional re-key target tenant
     */
    public ParticipantContextMigration(MongoTemplate mongoTemplate, DcpAuditProperties auditProperties,
                                       DcpProperties dcpProperties) {
        this.mongoTemplate = mongoTemplate;
        this.auditProperties = auditProperties;
        this.dcpProperties = dcpProperties;
    }

    /**
     * Adds the default participant to legacy records and creates query indexes.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void migrate() {
        migrateCollection("credential_requests", Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "issuerPid"),
                        Indexes.ascending(PARTICIPANT, "holderPid")));
        migrateCollection("key_metadata", Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "active"),
                        Indexes.ascending(PARTICIPANT, "alias"),
                        Indexes.ascending(PARTICIPANT, "archived")));
        migrateCollection("verifiable_credentials", Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "holderDid", "credentialType"),
                        Indexes.ascending(PARTICIPANT, "holderDid", "_id")));
        migrateCollection("credential_status_records", Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "requestId")));
        migrateCollection("status_lists", Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "_id"),
                        Indexes.ascending(PARTICIPANT, "issuerDid", "statusPurpose", "profile", "createdAt")));
        migrateCollection(DcpAuditEvent.DEFAULT_COLLECTION, Filters.exists(PARTICIPANT, false),
                List.of(Indexes.ascending(PARTICIPANT, "timestamp")));

        String auditCollection = auditProperties.getCollectionName();
        if (!DcpAuditEvent.DEFAULT_COLLECTION.equals(auditCollection)) {
            Bson legacyDcpEvent = Filters.and(Filters.exists(PARTICIPANT, false),
                    Filters.eq("_class", DcpAuditEvent.class.getName()));
            migrateCollection(auditCollection, legacyDcpEvent, List.of(Indexes.ascending(PARTICIPANT, "timestamp")));
        }

        rekeyDefaultParticipant();
    }

    private void migrateCollection(String name, Bson filter, List<Bson> indexes) {
        MongoCollection<Document> collection = mongoTemplate.getCollection(name);
        collection.updateMany(filter, Updates.set(PARTICIPANT, ParticipantContext.DEFAULT_ID));
        indexes.forEach(collection::createIndex);
    }

    /**
     * Moves every DCP record still tagged with the {@value ParticipantContext#DEFAULT_ID}
     * participant context to the tenant configured by {@code dcp.participant.migrate-default-to}.
     * Does nothing when that property is unset. Idempotent: a record already moved no longer
     * matches the {@value ParticipantContext#DEFAULT_ID} filter on a later run.
     */
    private void rekeyDefaultParticipant() {
        String migrateTo = dcpProperties.getParticipant().getMigrateDefaultTo();
        if (!StringUtils.hasText(migrateTo)) {
            return;
        }
        Set<String> collectionNames = new LinkedHashSet<>(PARTICIPANT_SCOPED_COLLECTIONS);
        collectionNames.add(DcpAuditEvent.DEFAULT_COLLECTION);
        collectionNames.add(auditProperties.getCollectionName());

        long movedRecords = 0;
        for (String name : collectionNames) {
            MongoCollection<Document> collection = mongoTemplate.getCollection(name);
            UpdateResult result = collection.updateMany(
                    Filters.eq(PARTICIPANT, ParticipantContext.DEFAULT_ID), Updates.set(PARTICIPANT, migrateTo));
            movedRecords += result.getModifiedCount();
        }
        log.info("Re-keyed {} default-participant DCP record(s) to tenant '{}'", movedRecords, migrateTo);
    }
}
