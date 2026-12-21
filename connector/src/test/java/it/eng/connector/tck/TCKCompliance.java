package it.eng.connector.tck;

import it.eng.connector.integration.BaseIntegrationTest;
import it.eng.tools.auth.ConnectorCredentialProvider;
import it.eng.tools.s3.service.S3ClientService;
import it.eng.tools.s3.util.S3Utils;
import it.eng.tools.service.TenantBucketResolver;
import org.eclipse.dataspacetck.core.system.ConsoleMonitor;
import org.eclipse.dataspacetck.runtime.TckRuntime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

@ActiveProfiles("tck")
@Profile("tck")
//@Disabled("Disabled until WE can run it in CI/CD")
public class TCKCompliance extends BaseIntegrationTest {

    /** Number of contract negotiation provider datasets per test group: CN_01_01..04, CN_02_01..07, CN_03_01..04. */
    private static final int[] CN_PROVIDER_MAX = {4, 7, 4};
    private static final byte[] TCK_DATASET_CONTENT =
            "{\"dataset\":\"TCK negotiation dataset\"}".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private ConnectorCredentialProvider connectorCredentialProvider;
    @Autowired
    private S3ClientService s3ClientService;
    @Autowired
    private TenantBucketResolver tenantBucketResolver;

    @Test
    void assertDspCompatibility() throws Exception {
        var monitor = new ConsoleMonitor(true, true);

        seedNegotiationDatasetObjects();

        Map<String, String> properties = createProperties();

        var result = TckRuntime.Builder.newInstance()
                .properties(properties) // Add any additional properties if needed
                .addPackage("org.eclipse.dataspacetck.dsp.verification")
                .monitor(monitor)
                .build()
                .execute();

        if (!result.getFailures().isEmpty()) {
            var failures = result.getFailures().stream()
                    .map(f -> "- " + f.getTestIdentifier().getDisplayName() + " (" + f.getException() + ")")
                    .collect(Collectors.joining("\n"));
            Assertions.fail(result.getTotalFailureCount() + " TCK test cases failed:\n" + failures);
        }
    }

    private Map<String, String> createProperties() {
        Map<String, String> properties = new HashMap<>();
        // Basic configuration
        properties.put("dataspacetck.debug", "true");
        properties.put("dataspacetck.launcher", "org.eclipse.dataspacetck.dsp.system.DspSystemLauncher");
        properties.put("dataspacetck.dsp.local.connector", "false");
        properties.put("dataspacetck.dsp.connector.agent.id", "CONNECTOR_UNDER_TEST");
        properties.put("dataspacetck.dsp.connector.http.url", "http://localhost:8080");
        properties.put("dataspacetck.dsp.connector.http.base.url", "http://localhost:8080");
        String protocolToken = connectorCredentialProvider.issueConnectorToken();
        if (protocolToken == null) {
            throw new IllegalStateException("Could not mint the protocol token for the TCK run");
        }
        properties.put("dataspacetck.dsp.connector.http.headers.authorization", "Bearer " + protocolToken);
        properties.put("dataspacetck.dsp.connector.negotiation.initiate.url", "http://localhost:8080/consumer/negotiations/tck");
        properties.put("dataspacetck.dsp.connector.transfer.initiate.url", "http://localhost:8080/consumer/transfers/tck");


        // Sets the dataset and offer ids to use for contract negotiation scenarios
        // contract negotiation provider
        for (int i = 1; i <= CN_PROVIDER_MAX.length; i++) {
            for (int j = 1; j <= CN_PROVIDER_MAX[i - 1]; j++) {
                String prefix = String.format("CN_%02d_%02d_", i, j);
                String datasetId = negotiationDatasetId(i, j);
                String offerId = String.format("CD123:%s:456", datasetId);
                properties.put(prefix + "DATASETID", datasetId);
                properties.put(prefix + "OFFERID", offerId);
            }
        }

        // contract negotiation consumer
        // per user's mapping: CN_C_01_01..04, CN_C_02_01..06, CN_C_03_01..06
        int[] cnConsumerMax = {4, 6, 6};
        for (int i = 1; i <= 3; i++) {
            int max = cnConsumerMax[i - 1];
            for (int j = 1; j <= max; j++) {
                properties.put(String.format("CN_C_%02d_%02d_DATASETID", i, j), String.format("ACNC%02d%02d", i, j));
            }
        }

        // Transfer process provider properties
        for (int i = 1; i <= 3; i++) {
            for (int j = 1; j <= 6; j++) {
                String prefix = String.format("TP_%02d_%02d_", i, j);
                properties.put(prefix + "AGREEMENTID", "ATP0" + i + "0" + j);
                properties.put(prefix + "FORMAT", "HttpData-PULL");
            }
        }

        // Transfer process consumer properties
        for (int i = 1; i <= 3; i++) {
            for (int j = 1; j <= 6; j++) {
                String prefix = String.format("TP_C_%02d_%02d_", i, j);
                properties.put(prefix + "AGREEMENTID", "ATPC0" + i + "0" + j);
                properties.put(prefix + "FORMAT", "HttpData-PULL");
            }
        }

        // Catalog properties
        for (int i = 1; i <= 2; i++) {
            // datasetId from initial_data_tck.json
            properties.put(String.format("CAT_01_%02d_DATASETID", i), "urn:uuid:fdc45798-a222-4955-8baf-ab7fd66ac4d5");
        }
        properties.put(String.format("CAT_01_%02d_DATASETID", 3), "dataset_not_found");
        return properties;
    }

    /**
     * Uploads an S3 object for every contract negotiation provider dataset, so the FILE artifacts
     * seeded in initial_data-tck.json pass the catalog's S3 object-exists check.
     */
    private void seedNegotiationDatasetObjects() throws IOException, ExecutionException, InterruptedException {
        String bucketName = tenantBucketResolver.resolveBucketName(TENANT_ID);
        String contentDisposition = ContentDisposition.attachment()
                .filename("ENG employee.json")
                .build()
                .toString();
        for (String datasetId : negotiationDatasetIds()) {
            Map<String, String> destinationS3Properties = Map.of(
                    S3Utils.OBJECT_KEY, datasetId,
                    S3Utils.BUCKET_NAME, bucketName,
                    S3Utils.ENDPOINT_OVERRIDE, s3Properties.getEndpoint(),
                    S3Utils.REGION, s3Properties.getRegion(),
                    S3Utils.ACCESS_KEY, s3Properties.getAccessKey(),
                    S3Utils.SECRET_KEY, s3Properties.getSecretKey());
            try (InputStream inputStream = new ByteArrayInputStream(TCK_DATASET_CONTENT)) {
                s3ClientService.uploadFile(inputStream, destinationS3Properties,
                        MediaType.APPLICATION_JSON_VALUE, contentDisposition).get();
            }
        }
    }

    private static List<String> negotiationDatasetIds() {
        List<String> datasetIds = new ArrayList<>();
        for (int i = 1; i <= CN_PROVIDER_MAX.length; i++) {
            for (int j = 1; j <= CN_PROVIDER_MAX[i - 1]; j++) {
                datasetIds.add(negotiationDatasetId(i, j));
            }
        }
        return List.copyOf(datasetIds);
    }

    private static String negotiationDatasetId(int group, int index) {
        return String.format("ACN%02d%02d", group, index);
    }
}
