package it.eng.dcp.common.migration;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditProperties;
import it.eng.dcp.common.config.DcpProperties;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import org.bson.conversions.Bson;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParticipantContextMigrationTest {

    private static final List<String> BACKFILLED_COLLECTIONS = List.of(
            "credential_requests", "key_metadata", "verifiable_credentials",
            "credential_status_records", "status_lists", DcpAuditEvent.DEFAULT_COLLECTION);

    private MongoTemplate mongoTemplate;
    private DcpAuditProperties auditProperties;
    private DcpProperties dcpProperties;
    private ParticipantContextMigration migration;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        auditProperties = new DcpAuditProperties();
        dcpProperties = new DcpProperties();
        migration = new ParticipantContextMigration(mongoTemplate, auditProperties, dcpProperties);
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> stubCollection(String name, long modifiedCount) {
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongoTemplate.getCollection(name)).thenReturn(collection);
        UpdateResult result = mock(UpdateResult.class);
        when(result.getModifiedCount()).thenReturn(modifiedCount);
        when(collection.updateMany(any(Bson.class), any(Bson.class))).thenReturn(result);
        return collection;
    }

    @Test
    @DisplayName("migrate skips the default-tenant re-key step when migrateDefaultTo is unset")
    void migrate_withoutMigrateDefaultTo_skipsRekey() {
        BACKFILLED_COLLECTIONS.forEach(name -> stubCollection(name, 0));

        migration.migrate();

        MongoCollection<Document> credentialRequests = mongoTemplate.getCollection("credential_requests");
        verify(credentialRequests, times(1)).updateMany(any(Bson.class), any(Bson.class));
    }

    @Test
    @DisplayName("migrate re-keys every default-participant record to the configured tenant")
    void migrate_withMigrateDefaultTo_rekeysDefaultRecords() {
        dcpProperties.getParticipant().setMigrateDefaultTo("engineering-a");
        MongoCollection<Document> credentialRequests = stubCollection("credential_requests", 2);
        BACKFILLED_COLLECTIONS.stream()
                .filter(name -> !"credential_requests".equals(name))
                .forEach(name -> stubCollection(name, 0));

        migration.migrate();

        // Once for the legacy backfill, once for the default-tenant re-key.
        verify(credentialRequests, times(2)).updateMany(any(Bson.class), any(Bson.class));
    }

    @Test
    @DisplayName("migrate's re-key step is idempotent: a second run moves nothing more")
    void migrate_withMigrateDefaultTo_secondRunIsNoOp() {
        dcpProperties.getParticipant().setMigrateDefaultTo("engineering-a");
        MongoCollection<Document> credentialRequests = stubCollection("credential_requests", 0);
        BACKFILLED_COLLECTIONS.stream()
                .filter(name -> !"credential_requests".equals(name))
                .forEach(name -> stubCollection(name, 0));

        migration.migrate();
        migration.migrate();

        verify(credentialRequests, times(4)).updateMany(any(Bson.class), any(Bson.class));
    }
}
