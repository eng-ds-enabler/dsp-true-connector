package it.eng.dcp.issuer.integration;

import it.eng.dcp.common.service.sts.JtiReplayCache;
import it.eng.dcp.common.service.sts.MongoJtiReplayCache;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replay protection shared across replicas: the Issuer application context and a second application
 * context use the same MongoDB, as two connector replicas would.
 */
class JtiReplayCacheReplicaIT extends BaseIssuerIntegrationTest {

    private static final String DATABASE = "issuer_test_db";
    private static final String PARTICIPANT_A = "tenant-a";
    private static final String PARTICIPANT_B = "tenant-b";
    private static final int CONCURRENT_ATTEMPTS = 16;

    private static ConfigurableApplicationContext secondReplica;

    @Autowired
    private JtiReplayCache firstReplicaCache;

    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeAll
    static void startSecondReplica() {
        secondReplica = new SpringApplicationBuilder(SecondReplicaConfiguration.class)
                .web(WebApplicationType.NONE)
                .run("--spring.data.mongodb.host=" + mongoDBContainer.getHost(),
                        "--spring.data.mongodb.port=" + mongoDBContainer.getFirstMappedPort(),
                        "--spring.data.mongodb.database=" + DATABASE);
    }

    @AfterAll
    static void stopSecondReplica() {
        if (secondReplica != null) {
            secondReplica.close();
        }
    }

    @Test
    @DisplayName("The application uses the MongoDB replay cache")
    void applicationUsesMongoCache() {
        assertInstanceOf(MongoJtiReplayCache.class, firstReplicaCache);
        assertEquals(DATABASE, mongoTemplate.getDb().getName());
    }

    @Test
    @DisplayName("A jti seen by one replica is rejected by the other, in both directions")
    void jtiSeenByOneReplicaIsRejectedByTheOther() {
        Instant expiry = Instant.now().plusSeconds(120);

        firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-a-to-b", expiry);
        assertThrows(IllegalStateException.class, () -> secondReplicaCache().checkAndPut(PARTICIPANT_A, "jti-a-to-b", expiry));

        secondReplicaCache().checkAndPut(PARTICIPANT_A, "jti-b-to-a", expiry);
        assertThrows(IllegalStateException.class, () -> firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-b-to-a", expiry));
    }

    @Test
    @DisplayName("The same jti under another participant is independent across replicas")
    void sameJtiUnderAnotherParticipantIsIndependent() {
        Instant expiry = Instant.now().plusSeconds(120);
        firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-shared", expiry);

        assertDoesNotThrow(() -> secondReplicaCache().checkAndPut(PARTICIPANT_B, "jti-shared", expiry));
        assertThrows(IllegalStateException.class, () -> firstReplicaCache.checkAndPut(PARTICIPANT_B, "jti-shared", expiry));
    }

    @Test
    @DisplayName("An expired entry not yet removed by the TTL monitor does not block the jti")
    void expiredEntryDoesNotBlockTheJti() throws InterruptedException {
        firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-expired", Instant.now().plusMillis(100));
        Thread.sleep(200);

        assertDoesNotThrow(() -> secondReplicaCache().checkAndPut(PARTICIPANT_A, "jti-expired", Instant.now().plusSeconds(120)));
        assertThrows(IllegalStateException.class,
                () -> firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-expired", Instant.now().plusSeconds(120)));
    }

    @Test
    @DisplayName("Concurrent presentations of one jti to both replicas are accepted exactly once")
    void concurrentPresentationsAcceptedOnce() throws Exception {
        Instant expiry = Instant.now().plusSeconds(120);
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_ATTEMPTS; i++) {
            JtiReplayCache cache = i % 2 == 0 ? firstReplicaCache : secondReplicaCache();
            attempts.add(() -> {
                try {
                    cache.checkAndPut(PARTICIPANT_A, "jti-concurrent", expiry);
                    return true;
                } catch (IllegalStateException e) {
                    return false;
                }
            });
        }

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_ATTEMPTS);
        try {
            long accepted = 0;
            for (Future<Boolean> result : executor.invokeAll(attempts)) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertEquals(1, accepted);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Entries are stored per participant and jti with a TTL index on the expiry")
    void entriesCarryParticipantAndTtlIndexExists() {
        Instant expiry = Instant.now().plusSeconds(120);
        firstReplicaCache.checkAndPut(PARTICIPANT_A, "jti-stored", expiry);

        Document stored = mongoTemplate.getCollection(MongoJtiReplayCache.COLLECTION)
                .find(new Document("_id", new Document("participantContextId", PARTICIPANT_A).append("jti", "jti-stored")))
                .first();
        assertEquals(PARTICIPANT_A, stored.getString("participantContextId"));
        assertEquals("jti-stored", stored.getString("jti"));
        assertEquals(expiry.toEpochMilli(), stored.getDate("expiresAt").getTime());

        assertTrue(mongoTemplate.getCollection(MongoJtiReplayCache.COLLECTION).listIndexes().into(new ArrayList<>())
                .stream()
                .anyMatch(index -> ((Document) index.get("key")).containsKey("expiresAt")
                        && ((Number) index.get("expireAfterSeconds")).longValue() == 0L));
    }

    private static JtiReplayCache secondReplicaCache() {
        return secondReplica.getBean(JtiReplayCache.class);
    }

    /** A second replica: only MongoDB and the replay cache. */
    @Configuration
    @ImportAutoConfiguration({MongoAutoConfiguration.class, MongoDataAutoConfiguration.class})
    @Import(MongoJtiReplayCache.class)
    static class SecondReplicaConfiguration {
    }
}
