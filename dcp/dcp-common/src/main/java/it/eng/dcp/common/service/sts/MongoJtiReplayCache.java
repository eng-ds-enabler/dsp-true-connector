package it.eng.dcp.common.service.sts;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * JTI replay cache stored in MongoDB, shared by every replica that uses the same database.
 *
 * <p>Each entry is a document whose {@code _id} is the participant context ID and the {@code jti}, so the
 * same {@code jti} under another participant is independent. A TTL index on {@code expiresAt} removes
 * entries after they expire. Because the TTL monitor runs only periodically, an expired entry that still
 * exists is overwritten instead of reported as a replay.
 */
@Component
public class MongoJtiReplayCache implements JtiReplayCache {

    /** MongoDB collection holding the replay-protection entries. */
    public static final String COLLECTION = "dcp_jti_replay_cache";

    static final String PARTICIPANT = "participantContextId";
    static final String JTI = "jti";
    static final String EXPIRES_AT = "expiresAt";
    static final String TTL_INDEX = "expiresAt_ttl";

    private static final String ID = "_id";

    private final MongoTemplate mongoTemplate;

    /**
     * Creates the cache.
     *
     * @param mongoTemplate the MongoDB access
     */
    public MongoJtiReplayCache(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Creates the TTL index that removes expired entries. Idempotent, run at startup.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void createIndexes() {
        collection().createIndex(Indexes.ascending(EXPIRES_AT),
                new IndexOptions().name(TTL_INDEX).expireAfter(0L, TimeUnit.SECONDS));
    }

    /**
     * Records the JTI for the participant in one atomic upsert. The upsert matches only an expired entry;
     * when an unexpired entry exists, the insert it falls back to collides on {@code _id}, which is a replay.
     *
     * @param participantContextId the participant context the token was presented to
     * @param jti the JWT ID to check and insert
     * @param expiry the instant until which this JTI must be remembered
     * @throws IllegalStateException if the JTI is already present for the participant and not expired
     */
    @Override
    public void checkAndPut(String participantContextId, String jti, Instant expiry) {
        Objects.requireNonNull(participantContextId, "participantContextId");
        Objects.requireNonNull(jti, "jti");
        Objects.requireNonNull(expiry, "expiry");
        Document id = new Document(PARTICIPANT, participantContextId).append(JTI, jti);
        try {
            collection().updateOne(
                    Filters.and(Filters.eq(ID, id), Filters.lt(EXPIRES_AT, Date.from(Instant.now()))),
                    Updates.combine(
                            Updates.set(EXPIRES_AT, Date.from(expiry)),
                            Updates.setOnInsert(PARTICIPANT, participantContextId),
                            Updates.setOnInsert(JTI, jti)),
                    new UpdateOptions().upsert(true));
        } catch (MongoWriteException e) {
            if (ErrorCategory.fromErrorCode(e.getError().getCode()) == ErrorCategory.DUPLICATE_KEY) {
                throw new IllegalStateException("Replay detected for jti: " + jti, e);
            }
            throw e;
        }
    }

    private MongoCollection<Document> collection() {
        return mongoTemplate.getCollection(COLLECTION);
    }
}
