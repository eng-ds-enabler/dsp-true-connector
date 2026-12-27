package it.eng.connector.integration.datatransfer;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import it.eng.catalog.model.Catalog;
import it.eng.catalog.model.Dataset;
import it.eng.catalog.repository.CatalogRepository;
import it.eng.catalog.repository.DatasetRepository;
import it.eng.catalog.serializer.CatalogSerializer;
import it.eng.catalog.service.DatasetService;
import it.eng.catalog.util.CatalogMockObjectUtil;
import it.eng.connector.integration.BaseIntegrationTest;
import it.eng.connector.util.TestUtil;
import it.eng.datatransfer.model.DataTransferFormat;
import it.eng.datatransfer.model.TransferProcess;
import it.eng.datatransfer.model.TransferState;
import it.eng.datatransfer.repository.TransferProcessRepository;
import it.eng.negotiation.model.Action;
import it.eng.negotiation.model.Agreement;
import it.eng.negotiation.model.Constraint;
import it.eng.negotiation.model.ContractNegotiation;
import it.eng.negotiation.model.ContractNegotiationState;
import it.eng.negotiation.model.LeftOperand;
import it.eng.negotiation.model.NegotiationMockObjectUtil;
import it.eng.negotiation.model.Operator;
import it.eng.negotiation.model.Permission;
import it.eng.negotiation.model.PolicyEnforcement;
import it.eng.negotiation.repository.AgreementRepository;
import it.eng.negotiation.repository.ContractNegotiationRepository;
import it.eng.negotiation.repository.PolicyEnforcementRepository;
import it.eng.tools.controller.ApiEndpoints;
import it.eng.tools.model.IConstants;
import it.eng.tools.s3.service.S3BucketProvisionService;
import it.eng.tools.s3.service.S3ClientService;
import it.eng.tools.service.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithUserDetails;
import org.wiremock.spring.InjectWireMock;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests verifying provider-side policy enforcement before transfer start
 * for HTTP-PULL and HTTP-PUSH transfers.
 */
public class ProviderPolicyEnforcementIT extends BaseIntegrationTest {

    @InjectWireMock
    private WireMockServer wiremock;

    @Autowired
    private TransferProcessRepository transferProcessRepository;

    @Autowired
    private AgreementRepository agreementRepository;

    @Autowired
    private ContractNegotiationRepository contractNegotiationRepository;

    @Autowired
    private PolicyEnforcementRepository policyEnforcementRepository;

    @Autowired
    private CatalogRepository catalogRepository;

    @Autowired
    private DatasetRepository datasetRepository;

    @Autowired
    private DatasetService datasetService;

    @Autowired
    private S3ClientService s3ClientService;

    @Autowired
    private S3BucketProvisionService s3BucketProvisionService;

    private Dataset dataset;

    @BeforeEach
    void setUp() {
        wiremock.resetAll();
        dataset = createDatasetWithS3Artifact();
    }

    @AfterEach
    void cleanup() {
        transferProcessRepository.deleteAll();
        agreementRepository.deleteAll();
        contractNegotiationRepository.deleteAll();
        policyEnforcementRepository.deleteAll();
        datasetRepository.deleteAll();
        catalogRepository.deleteAll();
        if (s3BucketProvisionService.bucketExists(getTenantBucketName())) {
            List<String> files = s3ClientService.listFiles(getTenantBucketName());
            if (files != null) {
                for (String file : files) {
                    s3ClientService.deleteFile(getTenantBucketName(), file);
                }
            }
        }
    }

    @Test
    @DisplayName("Provider HTTP-PULL startTransfer terminates immediately when policy is denied (no TransferStartMessage or presigned URL)")
    @WithUserDetails(TestUtil.API_USER)
    void startTransfer_httpPull_policyDenied_terminatesImmediately() throws Exception {
        Constraint expiredConstraint = Constraint.Builder.newInstance()
                .leftOperand(LeftOperand.DATE_TIME)
                .operator(Operator.GT)
                .rightOperand(LocalDateTime.now().plusDays(1).format(DateTimeFormatter.ISO_DATE_TIME))
                .build();
        Agreement agreement = saveFinalizedAgreement(List.of(expiredConstraint));

        String consumerPid = createNewId();
        String providerPid = createNewId();
        TransferProcess tp = saveProviderRequestedTransfer(agreement.getId(), consumerPid, providerPid,
                DataTransferFormat.HTTP_PULL.format());

        WireMock.stubFor(WireMock.post(urlEqualTo("/transfers/" + consumerPid + "/termination"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)));

        mockMvc.perform(put(ApiEndpoints.TRANSFER_DATATRANSFER_V1 + "/" + tp.getId() + "/start")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        wiremock.verify(0, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/start")));
        wiremock.verify(1, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/termination")));

        TransferProcess updated = transferProcessRepository.findById(tp.getId()).orElseThrow();
        assertEquals(TransferState.TERMINATED, updated.getState());
        assertNull(updated.getDataAddress());
    }

    @Test
    @DisplayName("Provider HTTP-PUSH startTransfer terminates immediately when policy is denied (no TransferStartMessage)")
    @WithUserDetails(TestUtil.API_USER)
    void startTransfer_httpPush_policyDenied_terminatesImmediately() throws Exception {
        Constraint expiredConstraint = Constraint.Builder.newInstance()
                .leftOperand(LeftOperand.DATE_TIME)
                .operator(Operator.GT)
                .rightOperand(LocalDateTime.now().plusDays(1).format(DateTimeFormatter.ISO_DATE_TIME))
                .build();
        Agreement agreement = saveFinalizedAgreement(List.of(expiredConstraint));

        String consumerPid = createNewId();
        String providerPid = createNewId();
        TransferProcess tp = saveProviderRequestedTransfer(agreement.getId(), consumerPid, providerPid,
                DataTransferFormat.HTTP_PUSH.format());

        WireMock.stubFor(WireMock.post(urlEqualTo("/transfers/" + consumerPid + "/termination"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)));

        mockMvc.perform(put(ApiEndpoints.TRANSFER_DATATRANSFER_V1 + "/" + tp.getId() + "/start")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        wiremock.verify(0, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/start")));
        wiremock.verify(1, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/termination")));

        TransferProcess updated = transferProcessRepository.findById(tp.getId()).orElseThrow();
        assertEquals(TransferState.TERMINATED, updated.getState());
    }

    @Test
    @DisplayName("Provider HTTP-PULL startTransfer skips COUNT constraints and starts when other constraints pass")
    @WithUserDetails(TestUtil.API_USER)
    void startTransfer_httpPull_skipsCountConstraintOnProvider() throws Exception {
        Constraint countConstraint = Constraint.Builder.newInstance()
                .leftOperand(LeftOperand.COUNT)
                .operator(Operator.LT)
                .rightOperand("5")
                .build();
        Constraint validDateConstraint = Constraint.Builder.newInstance()
                .leftOperand(LeftOperand.DATE_TIME)
                .operator(Operator.GT)
                .rightOperand(LocalDateTime.now().minusDays(1).format(DateTimeFormatter.ISO_DATE_TIME))
                .build();
        Agreement agreement = saveFinalizedAgreement(List.of(countConstraint, validDateConstraint));
        policyEnforcementRepository.save(new PolicyEnforcement(createNewId(), agreement.getId(), 99, TENANT_ID));

        String consumerPid = createNewId();
        String providerPid = createNewId();
        TransferProcess tp = saveProviderRequestedTransfer(agreement.getId(), consumerPid, providerPid,
                DataTransferFormat.HTTP_PULL.format());

        WireMock.stubFor(WireMock.post(urlEqualTo("/transfers/" + consumerPid + "/start"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)));

        mockMvc.perform(put(ApiEndpoints.TRANSFER_DATATRANSFER_V1 + "/" + tp.getId() + "/start")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        wiremock.verify(1, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/start")));
        wiremock.verify(0, postRequestedFor(urlEqualTo("/transfers/" + consumerPid + "/termination")));

        TransferProcess updated = transferProcessRepository.findById(tp.getId()).orElseThrow();
        assertEquals(TransferState.STARTED, updated.getState());
        assertNotNull(updated.getDataAddress());
        assertNotNull(updated.getDataAddress().getEndpoint());
    }

    private Agreement saveFinalizedAgreement(List<Constraint> constraints) {
        Agreement agreement = Agreement.Builder.newInstance()
                .id(createNewId())
                .assignee(NegotiationMockObjectUtil.ASSIGNEE)
                .assigner(NegotiationMockObjectUtil.ASSIGNER)
                .target(dataset.getId())
                .timestamp(Instant.now().toString())
                .tenantId(TENANT_ID)
                .permission(Collections.singletonList(Permission.Builder.newInstance()
                        .action(Action.USE)
                        .constraint(constraints)
                        .build()))
                .build();
        agreement = agreementRepository.save(agreement);

        ContractNegotiation negotiation = ContractNegotiation.Builder.newInstance()
                .id(createNewId())
                .agreement(agreement)
                .consumerPid(createNewId())
                .providerPid(createNewId())
                .state(ContractNegotiationState.FINALIZED)
                .role(IConstants.ROLE_PROVIDER)
                .tenantId(TENANT_ID)
                .build();
        contractNegotiationRepository.save(negotiation);
        return agreement;
    }

    private TransferProcess saveProviderRequestedTransfer(String agreementId, String consumerPid,
                                                          String providerPid, String format) {
        TransferProcess tp = TransferProcess.Builder.newInstance()
                .consumerPid(consumerPid)
                .providerPid(providerPid)
                .role(IConstants.ROLE_PROVIDER)
                .agreementId(agreementId)
                .datasetId(dataset.getId())
                .callbackAddress(wiremock.baseUrl())
                .state(TransferState.REQUESTED)
                .format(format)
                .tenantId(TENANT_ID)
                .build();
        return transferProcessRepository.save(tp);
    }

    private Dataset createDatasetWithS3Artifact() {
        Catalog catalog = CatalogMockObjectUtil.createNewCatalog();
        catalog.injectTenantId(TENANT_ID);
        catalogRepository.save(catalog);

        MockMultipartFile file = new MockMultipartFile(
                "file", "hello.txt", MediaType.TEXT_PLAIN_VALUE, "Hello, World!".getBytes());
        TenantContextHolder.setTenantId(TENANT_ID);
        try {
            return datasetService.saveDataset(
                    CatalogSerializer.deserializePlain(
                            CatalogSerializer.serializePlain(CatalogMockObjectUtil.DATASET), Dataset.class),
                    file);
        } finally {
            TenantContextHolder.clear();
        }
    }
}
