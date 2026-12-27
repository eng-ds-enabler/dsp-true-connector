package it.eng.connector.integration.datatransfer;

import it.eng.connector.integration.BaseIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies that the provider no longer serves artifacts itself: consumers always download from a presigned
 * S3 URL, so the former {@code GET /artifacts/{transactionId}} proxy route does not exist.
 */
public class DataTransferDownloadIT extends BaseIntegrationTest {

    private static final String TRANSACTION_ID = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("consumerPid|providerPid".getBytes(StandardCharsets.UTF_8));

    @Test
    @DisplayName("Former artifact route - not found without credentials")
    public void artifactRoute_notFound() throws Exception {
        mockMvc.perform(get("/artifacts/" + TRANSACTION_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Former artifact route - not found for a connector")
    @WithMockUser(roles = "CONNECTOR")
    public void artifactRoute_notFoundForConnector() throws Exception {
        mockMvc.perform(get("/artifacts/" + TRANSACTION_ID))
                .andExpect(status().isNotFound());
    }
}
