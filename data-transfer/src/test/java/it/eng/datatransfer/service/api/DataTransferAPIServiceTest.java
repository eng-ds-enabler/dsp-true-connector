package it.eng.datatransfer.service.api;

import org.springframework.data.domain.PageImpl;
import it.eng.tools.service.TenantContextHolder;
import com.fasterxml.jackson.databind.JsonNode;
import it.eng.datatransfer.exceptions.DataTransferAPIException;
import it.eng.datatransfer.exceptions.DownloadException;
import it.eng.datatransfer.exceptions.TransferPolicyDeniedException;
import it.eng.datatransfer.exceptions.TransferProcessInvalidStateException;
import it.eng.datatransfer.model.DataTransferFormat;
import it.eng.datatransfer.model.DataTransferRequest;
import it.eng.datatransfer.model.TransferProcess;
import it.eng.datatransfer.model.TransferState;
import it.eng.datatransfer.properties.DataTransferProperties;
import it.eng.datatransfer.repository.TransferProcessRepository;
import it.eng.datatransfer.serializer.TransferSerializer;
import it.eng.datatransfer.service.api.strategy.HttpPullTransferStrategy;
import it.eng.datatransfer.util.DataTransferMockObjectUtil;
import it.eng.tools.client.rest.OkHttpRestClient;
import it.eng.tools.controller.ApiEndpoints;
import it.eng.tools.event.AuditEventType;
import it.eng.tools.event.policyenforcement.ArtifactConsumedEvent;
import it.eng.tools.model.Artifact;
import it.eng.tools.model.IConstants;
import it.eng.tools.response.GenericApiResponse;
import it.eng.tools.s3.service.S3ClientService;
import it.eng.tools.service.AuditEventPublisher;
import it.eng.tools.service.TenantBucketResolver;
import it.eng.tools.usagecontrol.PolicyEnforcementResult;
import it.eng.tools.usagecontrol.UsageControlProperties;
import it.eng.tools.util.CredentialUtils;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.isA;

@ExtendWith(MockitoExtension.class)
class DataTransferAPIServiceTest {

    @Mock
    private UsageControlProperties usageControlProperties;
    @Mock
    private OkHttpRestClient okHttpRestClient;
    @Mock
    private DataTransferProperties properties;
    @Mock
    private GenericApiResponse<String> apiResponse;
    @Mock
    private CredentialUtils credentialUtils;
    @Mock
    private TransferProcessRepository transferProcessRepository;
    @Mock
    private S3ClientService s3ClientService;
    @Mock
    private TenantBucketResolver tenantBucketResolver;
    @Mock
    private AuditEventPublisher publisher;
    @Mock
    private DataTransferStrategyFactory transferStrategyFactory;
    @Mock
    private HttpPullTransferStrategy httpPullTransferStrategy;
    @Mock
    private Pageable pageable;
    @Mock
    private ArtifactTransferService artifactTransferService;

    @Captor
    private ArgumentCaptor<TransferProcess> argCaptorTransferProcess;
    @Captor
    private ArgumentCaptor<AuditEventType> eventTypeCaptor;
    @Captor
    private ArgumentCaptor<String> descriptionCaptor;
    @Captor
    private ArgumentCaptor<Map<String, Object>> argCaptorAuditEventDetails;

    @InjectMocks
    private DataTransferAPIService apiService;

    private final DataTransferRequest dataTransferRequest = new DataTransferRequest(DataTransferMockObjectUtil.TRANSFER_PROCESS_INITIALIZED.getId(),
            DataTransferFormat.HTTP_PULL.name(),
            null);

    @Test
    @DisplayName("Find transfer process by id - ignores other filters")
    public void findDataTransfers_byId() {
        String id = DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId();
        when(transferProcessRepository.findById(id))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER));
        TransferProcess response = apiService.findTransferProcessById(id);
        assertNotNull(response);
        assertEquals(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId(), response.getId());
        // Verify that dynamic filter method is not called when ID is provided
        verify(transferProcessRepository).findById(id);
    }

    @Test
    @DisplayName("Find transfer process with empty filters returns all")
    public void findDataTransfers_emptyFilters() {
        Map<String, Object> emptyFilters = new HashMap<>();

        when(transferProcessRepository.findWithDynamicFilters(eq(emptyFilters), eq(TransferProcess.class), eq(pageable)))
                .thenReturn(new PageImpl<>(Arrays.asList(
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER,
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED)
                ));

        Page<TransferProcess> response = apiService.findDataTransfers(emptyFilters, pageable);

        assertNotNull(response);
        assertEquals(2, response.getTotalElements());
        verify(transferProcessRepository).findWithDynamicFilters(anyMap(), eq(TransferProcess.class), any(Pageable.class));
    }

    @Test
    @DisplayName("Find transfer process with null filters returns all")
    public void findDataTransfers_nullFilters() {
        when(transferProcessRepository.findWithDynamicFilters(isNull(), eq(TransferProcess.class), eq(pageable)))
                .thenReturn(new PageImpl<>(Arrays.asList(
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER,
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED)
                ));

        Page<TransferProcess> response = apiService.findDataTransfers(null, pageable);

        assertNotNull(response);
        assertEquals(2, response.getTotalElements());
        verify(transferProcessRepository).findWithDynamicFilters(isNull(), eq(TransferProcess.class), eq(pageable));
    }

    @ParameterizedTest
    @DisplayName("Find transfer process with different filter combinations")
    @MethodSource("filterCombinations")
    void findDataTransfers_withFilters(String testName, Map<String, Object> filters, Page<TransferProcess> expectedResults) {
        when(transferProcessRepository.findWithDynamicFilters(anyMap(), eq(TransferProcess.class), any(Pageable.class)))
                .thenReturn(expectedResults);

        Page<TransferProcess> response = apiService.findDataTransfers(filters, pageable);

        assertNotNull(response);
        assertEquals(expectedResults.getNumberOfElements(), response.getTotalElements());
        verify(transferProcessRepository).findWithDynamicFilters(filters, TransferProcess.class, pageable);
    }

    private static Stream<Arguments> filterCombinations() {
        return Stream.of(
                Arguments.of("Find by datasetId only",
                        Map.of("datasetId", DataTransferMockObjectUtil.DATASET_ID),
                        new PageImpl<>(Collections.singletonList(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED))),

                Arguments.of("Find by datasetId and role",
                        Map.of(
                                "datasetId", DataTransferMockObjectUtil.DATASET_ID,
                                "role", IConstants.ROLE_PROVIDER),
                        new PageImpl<>(Collections.singletonList(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED))),

                Arguments.of("Find by state and role",
                        Map.of(
                                "state", TransferState.STARTED.name(),
                                "role", IConstants.ROLE_CONSUMER),
                        new PageImpl<>(Collections.singletonList(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED))),

                Arguments.of("Find by multiple states",
                        Map.of(
                                "state", Arrays.asList(TransferState.STARTED.name(), TransferState.COMPLETED.name()),
                                "role", IConstants.ROLE_PROVIDER),
                        new PageImpl<>(Arrays.asList(
                                DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED,
                                DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER))),

                Arguments.of("Find by providerPid only",
                        Map.of("providerPid", DataTransferMockObjectUtil.PROVIDER_PID),
                        new PageImpl<>(Collections.singletonList(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER))),

                Arguments.of("Find by consumerPid and state",
                        Map.of(
                                "consumerPid", DataTransferMockObjectUtil.CONSUMER_PID,
                                "state", TransferState.REQUESTED.name()),
                        new PageImpl<>(Collections.singletonList(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_CONSUMER)))
        );
    }

    @Test
    @DisplayName("Find transfer process with multi-value filters (IN query)")
    public void findDataTransfers_multiValueFilters() {
        Map<String, Object> filters = Map.of(
                "state", Arrays.asList(TransferState.STARTED.name(), TransferState.COMPLETED.name()),
                "role", IConstants.ROLE_PROVIDER
        );
        pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "timestamp"));

        when(transferProcessRepository.findWithDynamicFilters(anyMap(), eq(TransferProcess.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Arrays.asList(
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED,
                        DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER
                ), pageable, 2));

        Page<TransferProcess> response = apiService.findDataTransfers(filters, pageable);

        assertNotNull(response);
        assertEquals(2, response.getTotalElements());
        verify(transferProcessRepository).findWithDynamicFilters(filters, TransferProcess.class, pageable);
    }

    @Test
    @DisplayName("Request transfer process success")
    public void startNegotiation_success() {
        when(transferProcessRepository.findById(anyString())).thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_INITIALIZED));
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.getData()).thenReturn(TransferSerializer.serializeProtocol(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER));
        when(apiResponse.isSuccess()).thenReturn(true);
        when(properties.consumerCallbackAddress()).thenReturn(DataTransferMockObjectUtil.CALLBACK_ADDRESS);
        when(transferProcessRepository.save(any(TransferProcess.class))).thenReturn(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER);

        apiService.requestTransfer(dataTransferRequest);

        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(IConstants.ROLE_CONSUMER, argCaptorTransferProcess.getValue().getRole());

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_REQUESTED, null);
    }

    @Test
    @DisplayName("Request transfer process failed")
    public void startNegotiation_failed() {
        when(transferProcessRepository.findById(anyString())).thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_INITIALIZED));
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.getData()).thenReturn(TransferSerializer.serializeProtocol(DataTransferMockObjectUtil.TRANSFER_ERROR));
        when(properties.consumerCallbackAddress()).thenReturn(DataTransferMockObjectUtil.CALLBACK_ADDRESS);

        assertThrows(DataTransferAPIException.class, () ->
                apiService.requestTransfer(dataTransferRequest));

        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_REQUESTED, null);
    }

    @Test
    @DisplayName("Request transfer process - request not sent, no access token")
    public void requestTransfer_tokenUnavailable() {
        String reason = "Request not sent: no access token";
        when(transferProcessRepository.findById(anyString())).thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_INITIALIZED));
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class)))
                .thenReturn(GenericApiResponse.error(reason));
        when(properties.consumerCallbackAddress()).thenReturn(DataTransferMockObjectUtil.CALLBACK_ADDRESS);

        DataTransferAPIException exception = assertThrows(DataTransferAPIException.class, () ->
                apiService.requestTransfer(dataTransferRequest));

        assertTrue(exception.getMessage().contains(reason));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));
        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_REQUESTED, "Transfer process request failed");
        assertEquals(reason, argCaptorAuditEventDetails.getValue().get("errorMessage"));
    }

    @Test
    @DisplayName("Request transfer process json exception")
    public void startNegotiation_jsonException() {
        when(transferProcessRepository.findById(anyString())).thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_INITIALIZED));
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.getData()).thenReturn("not a JSON");
        when(apiResponse.isSuccess()).thenReturn(true);
        when(properties.consumerCallbackAddress()).thenReturn(DataTransferMockObjectUtil.CALLBACK_ADDRESS);

        assertThrows(DataTransferAPIException.class, () ->
                apiService.requestTransfer(dataTransferRequest));

        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Start transfer process success")
    public void startTransfer_success_requestedState() {
        stubProviderPolicyAllow(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getAgreementId());
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER));

        apiService.startTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId());

        verify(transferProcessRepository).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STARTED, null);
    }

    @Test
    @DisplayName("Start HTTP-PULL transfer - sends a presigned S3 URL for the dataset as the data address")
    public void startTransfer_httpPull_sendsPresignedUrl() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        stubProviderPolicyAllow(httpPullRequested.getAgreementId());
        String presignedUrl = "http://s3.example/bucket/" + DataTransferMockObjectUtil.DATASET_ID + "?X-Amz-Signature=abc";
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(artifactTransferService.findArtifact(httpPullRequested)).thenReturn(mock(Artifact.class));
        when(tenantBucketResolver.resolveBucketName(DataTransferMockObjectUtil.TENANT_ID)).thenReturn("tenant-bucket");
        when(s3ClientService.generateGetPresignedUrl("tenant-bucket", DataTransferMockObjectUtil.DATASET_ID, Duration.ofDays(7L)))
                .thenReturn(presignedUrl);
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);

        apiService.startTransfer(httpPullRequested.getId());

        ArgumentCaptor<JsonNode> startMessage = ArgumentCaptor.forClass(JsonNode.class);
        verify(okHttpRestClient).sendRequestProtocol(any(String.class), startMessage.capture(), any(Supplier.class));
        assertTrue(startMessage.getValue().toString().contains(presignedUrl));
        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(presignedUrl, argCaptorTransferProcess.getValue().getDataAddress().getEndpoint());
    }

    @Test
    @DisplayName("Start HTTP-PULL transfer failed - dataset has no artifact: 404 and no TransferStartMessage")
    public void startTransfer_httpPull_noArtifact() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        stubProviderPolicyAllow(httpPullRequested.getAgreementId());
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(artifactTransferService.findArtifact(httpPullRequested))
                .thenThrow(new DownloadException("No such data exists", HttpStatus.NOT_FOUND));

        DownloadException exception = assertThrows(DownloadException.class,
                () -> apiService.startTransfer(httpPullRequested.getId()));

        assertEquals(HttpStatus.NOT_FOUND, exception.getHttpStatus());
        verify(okHttpRestClient, never()).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(s3ClientService, never()).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
        verify(transferProcessRepository, never()).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Start HTTP-PULL transfer - explicit policy denial terminates immediately without presigned URL or TransferStartMessage")
    public void startTransfer_httpPull_policyDenied_terminatesImmediately() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        stubProviderPolicyDeny(httpPullRequested.getAgreementId(), "Policy expired");
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(okHttpRestClient.sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class)))
                .thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);

        assertThrows(TransferPolicyDeniedException.class, () -> apiService.startTransfer(httpPullRequested.getId()));

        verify(artifactTransferService, never()).findArtifact(any());
        verify(s3ClientService, never()).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
        verify(okHttpRestClient, never()).sendRequestProtocol(contains("/start"), any(JsonNode.class), any(Supplier.class));
        verify(okHttpRestClient).sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(TransferState.TERMINATED, argCaptorTransferProcess.getValue().getState());
    }

    @Test
    @DisplayName("Start HTTP-PUSH transfer - explicit policy denial terminates immediately without TransferStartMessage")
    public void startTransfer_httpPush_policyDenied_terminatesImmediately() {
        TransferProcess httpPushRequested = providerHttpPushRequested();
        stubProviderPolicyDeny(httpPushRequested.getAgreementId(), "Policy denied");
        when(transferProcessRepository.findById(httpPushRequested.getId())).thenReturn(Optional.of(httpPushRequested));
        when(okHttpRestClient.sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class)))
                .thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);

        assertThrows(TransferPolicyDeniedException.class, () -> apiService.startTransfer(httpPushRequested.getId()));

        verify(okHttpRestClient, never()).sendRequestProtocol(contains("/start"), any(JsonNode.class), any(Supplier.class));
        verify(okHttpRestClient).sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(TransferState.TERMINATED, argCaptorTransferProcess.getValue().getState());
    }

    @Test
    @DisplayName("Start provider transfer - evaluation service failure fails closed without starting or terminating")
    public void startTransfer_provider_policyServiceFailure_failsClosedWithoutTerminating() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + httpPullRequested.getAgreementId() + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(null);

        DataTransferAPIException ex = assertThrows(DataTransferAPIException.class,
                () -> apiService.startTransfer(httpPullRequested.getId()));
        assertFalse(ex instanceof TransferPolicyDeniedException);

        verify(s3ClientService, never()).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
        verify(okHttpRestClient, never()).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, never()).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Start provider transfer - non-decision error payload treated as service failure, not policy denial")
    public void startTransfer_provider_nonDecisionErrorPayload_failsClosedWithoutTerminating() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        // Simulate an error response without a typed PolicyEnforcementResult (e.g. HTTP 500 or DB error)
        GenericApiResponse<String> nonDecisionError = GenericApiResponse.error("Database connection refused");
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + httpPullRequested.getAgreementId() + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(TransferSerializer.serializePlain(nonDecisionError));

        DataTransferAPIException ex = assertThrows(DataTransferAPIException.class,
                () -> apiService.startTransfer(httpPullRequested.getId()));
        assertFalse(ex instanceof TransferPolicyDeniedException);

        verify(s3ClientService, never()).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
        verify(okHttpRestClient, never()).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, never()).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Start provider transfer - usage control disabled skips policy check and starts transfer")
    public void startTransfer_provider_usageControlDisabled_skipsPolicyCheckAndStarts() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        String presignedUrl = "http://s3.example/bucket/" + DataTransferMockObjectUtil.DATASET_ID + "?X-Amz-Signature=abc";
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(usageControlProperties.usageControlEnabled()).thenReturn(false);
        when(artifactTransferService.findArtifact(httpPullRequested)).thenReturn(mock(Artifact.class));
        when(tenantBucketResolver.resolveBucketName(DataTransferMockObjectUtil.TENANT_ID)).thenReturn("tenant-bucket");
        when(s3ClientService.generateGetPresignedUrl("tenant-bucket", DataTransferMockObjectUtil.DATASET_ID, Duration.ofDays(7L)))
                .thenReturn(presignedUrl);
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);

        apiService.startTransfer(httpPullRequested.getId());

        verify(okHttpRestClient, never()).sendInternalRequest(anyString(), any(HttpMethod.class), any());
        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(TransferState.STARTED, argCaptorTransferProcess.getValue().getState());
    }

    @Test
    @DisplayName("Start provider transfer - policy denial forces local TERMINATED when peer termination fails")
    public void startTransfer_provider_policyDenied_peerTerminationFails_forcesLocalTerminated() {
        TransferProcess httpPullRequested = providerHttpPullRequested();
        stubProviderPolicyDeny(httpPullRequested.getAgreementId(), "Policy denied");
        when(transferProcessRepository.findById(httpPullRequested.getId())).thenReturn(Optional.of(httpPullRequested));
        when(okHttpRestClient.sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class)))
                .thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(false);
        when(apiResponse.getMessage()).thenReturn("peer unreachable");

        assertThrows(TransferPolicyDeniedException.class, () -> apiService.startTransfer(httpPullRequested.getId()));

        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        assertEquals(TransferState.TERMINATED, argCaptorTransferProcess.getValue().getState());
    }

    @Test
    @DisplayName("Start transfer process failed - transfer process not found")
    public void startTransfer_failedNegotiationNotFound() {
        assertThrows(DataTransferAPIException.class, () -> apiService.startTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId()));

        verify(okHttpRestClient, times(0)).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_NOT_FOUND, null);
    }

    @ParameterizedTest
    @DisplayName("Start transfer process failed - wrong transfer process state")
    @MethodSource("startTransfer_wrongStates")
    public void startTransfer_wrongNegotiationState(TransferProcess input) {

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(input));

        assertThrows(TransferProcessInvalidStateException.class, //DataTransferAPIException.class,
                () -> apiService.startTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(transferProcessRepository).findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId());
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STATE_TRANSITION_ERROR, null);
    }

    @Test
    @DisplayName("Start transfer process failed - bad request")
    public void startTransfer_failedBadRequest() {
        stubProviderPolicyAllow(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getAgreementId());
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(false);
        when(apiResponse.getMessage()).thenReturn("error");
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER));

        assertThrows(DataTransferAPIException.class, () -> apiService.startTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER.getId()));

        verify(okHttpRestClient).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STARTED, null);
    }

    @Test
    @DisplayName("Complete transfer process success")
    public void completeTransfer_success_requestedState() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        apiService.completeTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId());

        verify(transferProcessRepository).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_COMPLETED, null);
    }

    @Test
    @DisplayName("Complete transfer process sends the outbound request under the transfer process's own tenant, "
            + "even without caller tenant context, and restores the previous context afterward")
    public void completeTransfer_resolvesOutboundCredentialsFromTransferProcessTenant() {
        List<String> tenantDuringOutboundCall = new ArrayList<>();
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class)))
                .thenAnswer(invocation -> {
                    tenantDuringOutboundCall.add(TenantContextHolder.getTenantId());
                    return apiResponse;
                });
        when(apiResponse.isSuccess()).thenReturn(true);
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        // Simulate the async download-executor thread: no caller tenant context is set.
        TenantContextHolder.clear();

        apiService.completeTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId());

        assertEquals(List.of(DataTransferMockObjectUtil.TENANT_ID), tenantDuringOutboundCall);
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("Complete transfer process failed - transfer process not found")
    public void completeTransfer_failedNegotiationNotFound() {
        assertThrows(DataTransferAPIException.class, () -> apiService.completeTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient, times(0)).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_NOT_FOUND, null);
    }

    @ParameterizedTest
    @DisplayName("Complete transfer process failed - wrong transfer process state")
    @MethodSource("completeTransfer_wrongStates")
    public void completeTransfer_wrongNegotiationState(TransferProcess input) {

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()))
                .thenReturn(Optional.of(input));

        assertThrows(TransferProcessInvalidStateException.class, //DataTransferAPIException.class,
                () -> apiService.completeTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()));

        verify(transferProcessRepository).findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId());
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STATE_TRANSITION_ERROR, null);
    }

    @Test
    @DisplayName("Complete transfer process failed - bad request")
    public void completeTransfer_failedBadRequest() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(false);
        when(apiResponse.getMessage()).thenReturn("error");
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        assertThrows(DataTransferAPIException.class, () -> apiService.completeTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_COMPLETED, null);
    }

    @Test
    @DisplayName("Suspend transfer process success")
    public void suspendTransfer_success_requestedState() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        apiService.suspendTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId());

        verify(transferProcessRepository).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_SUSPENDED, null);
    }

    @Test
    @DisplayName("Suspend transfer process failed - transfer process not found")
    public void suspendTransfer_failedNegotiationNotFound() {
        assertThrows(DataTransferAPIException.class, () -> apiService.suspendTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient, times(0)).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_NOT_FOUND, null);
    }

    @ParameterizedTest
    @DisplayName("Suspend transfer process failed - wrong transfer process state")
    @MethodSource("suspendTransfer_wrongStates")
    public void suspendTransfer_wrongNegotiationState(TransferProcess input) {

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()))
                .thenReturn(Optional.of(input));

        assertThrows(TransferProcessInvalidStateException.class, //DataTransferAPIException.class,
                () -> apiService.suspendTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()));

        verify(transferProcessRepository).findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId());
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STATE_TRANSITION_ERROR, null);
    }

    @Test
    @DisplayName("Suspend transfer process failed - bad request")
    public void suspendTransfer_failedBadRequest() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(false);
        when(apiResponse.getMessage()).thenReturn("error");
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        assertThrows(DataTransferAPIException.class, () -> apiService.suspendTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_SUSPENDED, null);
    }

    @Test
    @DisplayName("Terminate transfer process success")
    public void terminateTransfer_success_requestedState() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        apiService.terminateTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId());

        verify(transferProcessRepository).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_TERMINATED, null);
    }

    @Test
    @DisplayName("Terminate transfer process failed - transfer process not found")
    public void terminateTransfer_failedNegotiationNotFound() {
        assertThrows(DataTransferAPIException.class, () -> apiService.terminateTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient, times(0)).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_NOT_FOUND, null);
    }

    @ParameterizedTest
    @DisplayName("Terminate transfer process failed - wrong transfer process state")
    @MethodSource("terminateTransfer_wrongStates")
    public void terminateTransfer_wrongNegotiationState(TransferProcess input) {

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()))
                .thenReturn(Optional.of(input));

        assertThrows(TransferProcessInvalidStateException.class, //DataTransferAPIException.class,
                () -> apiService.terminateTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()));

        verify(transferProcessRepository).findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId());
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_STATE_TRANSITION_ERROR, null);
    }

    @Test
    @DisplayName("Terminate transfer process failed - bad request")
    public void terminateTransfer_failedBadRequest() {
        when(okHttpRestClient.sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class))).thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(false);
        when(apiResponse.getMessage()).thenReturn("Terminate transfer process failed");
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        assertThrows(DataTransferAPIException.class, () -> apiService.terminateTransfer(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(okHttpRestClient).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));

        verifyAuditEvent(AuditEventType.PROTOCOL_TRANSFER_TERMINATED, null);
    }

    @Test
    @DisplayName("Download data - success")
    public void downloadData_success() {
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"),
                "successful response");
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getAgreementId() + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));

        // First save (isDownloadInProgress=true): return the saved object as-is (realistic DB save behaviour).
        // Second save (completion): return the fully downloaded process.
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0))
                .thenReturn(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_AND_DOWNLOADED);
        when(transferStrategyFactory.getStrategy(any(String.class))).thenReturn(httpPullTransferStrategy);
        when(httpPullTransferStrategy.transfer(isA(TransferProcess.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        assertDoesNotThrow(() -> apiService.downloadData(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        verify(transferStrategyFactory, times(1)).getStrategy(any(String.class));
        verify(httpPullTransferStrategy).transfer(argCaptorTransferProcess.capture());
        // Two saves: once to mark isDownloadInProgress=true, once to mark isDownloaded=true on completion
        verify(transferProcessRepository, times(2)).save(argCaptorTransferProcess.capture());

        // The process passed to the strategy should have isDownloadInProgress=true
        TransferProcess processPassedToStrategy = argCaptorTransferProcess.getAllValues().get(0);
        assertEquals(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId(), processPassedToStrategy.getId());
        assertTrue(processPassedToStrategy.isDownloadInProgress());
        assertEquals(DataTransferFormat.HTTP_PULL.name(), processPassedToStrategy.getFormat());
    }

    @Test
    @DisplayName("Download data - fail - can not store data")
    public void downloadData_transferFail() {
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "successful response");
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));
        when(transferStrategyFactory.getStrategy(any(String.class))).thenReturn(httpPullTransferStrategy);
        // save returns the input as-is (realistic DB save); used for both isDownloadInProgress=true and the reset
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        doThrow(DataTransferAPIException.class).when(httpPullTransferStrategy).transfer(isA(TransferProcess.class));

        assertThrows(DataTransferAPIException.class,
                () -> apiService.downloadData(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        // Two saves: isDownloadInProgress=true at start, then isDownloadInProgress=false on failure reset
        verify(transferProcessRepository, times(2)).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Download data - fail - strategy not found")
    public void downloadData_fail_strategyNotFound() {
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED));

        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "successful response");
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));
        when(transferStrategyFactory.getStrategy(any(String.class)))
                .thenThrow(DataTransferAPIException.class);
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThrows(DataTransferAPIException.class,
                () -> apiService.downloadData(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED.getId()));

        // Two saves: isDownloadInProgress=true at start, then isDownloadInProgress=false on strategy error
        verify(transferProcessRepository, times(2)).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Download data (consumer) - fail - policy not valid does not auto-terminate")
    public void downloadData_fail_policyNotValid() {
        TransferProcess consumerStarted = consumerHttpPullStarted();
        when(transferProcessRepository.findById(consumerStarted.getId()))
                .thenReturn(Optional.of(consumerStarted));

        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.error(
                PolicyEnforcementResult.deny("Policy not valid"), "Policy not valid");
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + consumerStarted.getAgreementId() + "/enforce"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));
        // save is called once for isDownloadInProgress=true, then once to reset on policy failure
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CompletableFuture<Void> future = apiService.downloadData(consumerStarted.getId());

        assertTrue(future.isCompletedExceptionally());
        ExecutionException ex = assertThrows(ExecutionException.class, future::get);
        assertInstanceOf(TransferPolicyDeniedException.class, ex.getCause());

        // Two saves: isDownloadInProgress=true at start, then isDownloadInProgress=false on policy failure reset
        verify(transferProcessRepository, times(2)).save(any(TransferProcess.class));
        // Consumer side does not auto-terminate
        verify(okHttpRestClient, never()).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
    }

    @Test
    @DisplayName("Download data (provider HTTP-PUSH) - explicit policy denial terminates STARTED -> TERMINATED without accessing data")
    public void downloadData_providerHttpPush_policyDenied_terminatesImmediately() {
        TransferProcess providerStarted = providerHttpPushStarted();
        when(transferProcessRepository.findById(providerStarted.getId())).thenReturn(Optional.of(providerStarted));
        stubProviderPolicyDeny(providerStarted.getAgreementId(), "Policy expired before push");
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(okHttpRestClient.sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class)))
                .thenReturn(apiResponse);
        when(apiResponse.isSuccess()).thenReturn(true);

        CompletableFuture<Void> future = apiService.downloadData(providerStarted.getId());

        assertTrue(future.isCompletedExceptionally());
        ExecutionException ex = assertThrows(ExecutionException.class, future::get);
        assertInstanceOf(TransferPolicyDeniedException.class, ex.getCause());

        verify(transferStrategyFactory, never()).getStrategy(anyString());
        verify(okHttpRestClient).sendRequestProtocol(contains("/termination"), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(3)).save(argCaptorTransferProcess.capture());
        assertEquals(TransferState.TERMINATED, argCaptorTransferProcess.getAllValues().get(2).getState());
    }

    @Test
    @DisplayName("Download data (provider HTTP-PUSH) - evaluation service failure fails closed without terminating")
    public void downloadData_providerHttpPush_policyServiceFailure_failsClosedWithoutTerminating() {
        TransferProcess providerStarted = providerHttpPushStarted();
        when(transferProcessRepository.findById(providerStarted.getId())).thenReturn(Optional.of(providerStarted));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + providerStarted.getAgreementId() + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(null);
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CompletableFuture<Void> future = apiService.downloadData(providerStarted.getId());

        assertTrue(future.isCompletedExceptionally());
        ExecutionException ex = assertThrows(ExecutionException.class, future::get);
        assertInstanceOf(DataTransferAPIException.class, ex.getCause());
        assertFalse(ex.getCause() instanceof TransferPolicyDeniedException);

        verify(transferStrategyFactory, never()).getStrategy(anyString());
        verify(okHttpRestClient, never()).sendRequestProtocol(any(String.class), any(JsonNode.class), any(Supplier.class));
        verify(transferProcessRepository, times(2)).save(any(TransferProcess.class));
    }

    @ParameterizedTest
    @DisplayName("Download data - fail - wrong state")
    @MethodSource("download_wrongStates")
    public void downloadData_fail_wrongState(TransferProcess input) {
        when(transferProcessRepository.findById(input.getId()))
                .thenReturn(Optional.of(input));

        // Validation throws synchronously so the exception propagates directly to the caller.
        assertThrows(DataTransferAPIException.class, () -> apiService.downloadData(input.getId()));
    }

    @Test
    @DisplayName("Download data - fail - already downloaded")
    public void downloadData_fail_alreadyDownloaded() {
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_AND_DOWNLOADED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_AND_DOWNLOADED));

        // Validation throws synchronously so the exception propagates directly to the caller.
        DataTransferAPIException ex = assertThrows(DataTransferAPIException.class,
                () -> apiService.downloadData(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_AND_DOWNLOADED.getId()));
        assertTrue(ex.getMessage().contains("has already been downloaded"));
    }

    @Test
    @DisplayName("Download data - fail - download already in progress (isDownloadInProgress=true)")
    public void downloadData_fail_concurrentDownload() {
        // Simulate a transfer process that already has isDownloadInProgress=true in the DB
        // (set by a previous request that is still running or by the startup recovery scenario).
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_DOWNLOADING.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_DOWNLOADING));

        // Should throw synchronously since the guard check happens before the async work.
        DataTransferAPIException ex = assertThrows(DataTransferAPIException.class,
                () -> apiService.downloadData(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_DOWNLOADING.getId()));
        assertTrue(ex.getMessage().contains("already in progress"));

        // No save should be called — the guard aborted before any DB write.
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("Reset stale isDownloadInProgress flags on startup")
    public void resetStaleDownloadingFlags_resetsStaleRecords() {
        List<TransferProcess> staleProcesses = List.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED_DOWNLOADING);
        when(transferProcessRepository.findAllByIsDownloadInProgressTrue()).thenReturn(staleProcesses);
        when(transferProcessRepository.save(any(TransferProcess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // PostConstruct is not called by @InjectMocks, so invoke it directly.
        apiService.resetStaleDownloadingFlags();

        verify(transferProcessRepository).findAllByIsDownloadInProgressTrue();
        verify(transferProcessRepository).save(argCaptorTransferProcess.capture());
        TransferProcess savedProcess = argCaptorTransferProcess.getValue();
        assertFalse(savedProcess.isDownloadInProgress());
    }

    @Test
    @DisplayName("Reset stale isDownloadInProgress flags on startup - no stale records")
    public void resetStaleDownloadingFlags_noStaleRecords() {
        when(transferProcessRepository.findAllByIsDownloadInProgressTrue()).thenReturn(List.of());

        apiService.resetStaleDownloadingFlags();

        verify(transferProcessRepository).findAllByIsDownloadInProgressTrue();
        verify(transferProcessRepository, times(0)).save(any(TransferProcess.class));
    }

    @Test
    @DisplayName("View data - success")
    public void viewData_success() {
        String bucketName = "test-bucket";
        String objectKey = DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId();

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "successful response");
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));

        when(tenantBucketResolver.resolveBucketName(any())).thenReturn(bucketName);
        when(s3ClientService.fileExists(bucketName, objectKey)).thenReturn(true);

        when(s3ClientService.generateGetPresignedUrl(bucketName, objectKey, Duration.ofDays(7L)))
                .thenReturn("https://example.com/presigned-url");

        assertDoesNotThrow(() -> apiService.viewData(objectKey));

        verify(s3ClientService).fileExists(bucketName, objectKey);
        verify(s3ClientService).generateGetPresignedUrl(bucketName, objectKey, Duration.ofDays(7L));
        verify(publisher).publishEvent(any(ArtifactConsumedEvent.class));
    }

    @Test
    @DisplayName("View data - fail - generate presignURL exception")
    public void viewData_fail_canNotAccessData() {
        String bucketName = "test-bucket";
        String objectKey = DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId();

        when(transferProcessRepository.findById(objectKey))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "successful response");
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));

        when(tenantBucketResolver.resolveBucketName(any())).thenReturn(bucketName);
        when(s3ClientService.fileExists(bucketName, objectKey)).thenReturn(true);
        doThrow(RuntimeException.class).when(s3ClientService).generateGetPresignedUrl(bucketName, objectKey, Duration.ofDays(7L));

        assertThrows(DataTransferAPIException.class,
                () -> apiService.viewData(objectKey));
    }

    @Test
    @DisplayName("View data - fail - file not found")
    public void viewData_fail_fileNotFound() {
        String bucketName = "test-bucket";
        String objectKey = DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId();

        when(transferProcessRepository.findById(objectKey))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "successful response");
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));

        when(tenantBucketResolver.resolveBucketName(any())).thenReturn(bucketName);
        when(s3ClientService.fileExists(bucketName, objectKey)).thenReturn(false);

        assertThrows(DataTransferAPIException.class,
                () -> apiService.viewData(objectKey));

        verify(s3ClientService).fileExists(bucketName, objectKey);
    }


    @Test
    @DisplayName("View data - fail - policy not valid")
    public void viewData_fail_policyNotValid() {
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.error(
                PolicyEnforcementResult.deny("Policy not valid"), "Policy not valid");

        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED));
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(any(String.class), any(HttpMethod.class), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));

        assertThrows(TransferPolicyDeniedException.class,
                () -> apiService.viewData(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED.getId()));

        verify(s3ClientService, times(0)).fileExists(anyString(), anyString());
        verify(s3ClientService, times(0)).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("View data - fail - not downloaded")
    public void viewData_fail_notDownloaded() {
        when(transferProcessRepository.findById(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED_NOT_DOWNLOADED.getId()))
                .thenReturn(Optional.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED_NOT_DOWNLOADED));

        assertThrows(DataTransferAPIException.class,
                () -> apiService.viewData(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED_NOT_DOWNLOADED.getId()));

        verify(s3ClientService, times(0)).fileExists(anyString(), anyString());
        verify(s3ClientService, times(0)).generateGetPresignedUrl(anyString(), anyString(), any(Duration.class));
    }

    private static Stream<Arguments> startTransfer_wrongStates() {
        return Stream.of(
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_TERMINATED)
        );
    }

    private static Stream<Arguments> completeTransfer_wrongStates() {
        return Stream.of(
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_TERMINATED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_SUSPENDED_PROVIDER)
        );
    }

    private static Stream<Arguments> suspendTransfer_wrongStates() {
        return Stream.of(
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_TERMINATED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_SUSPENDED_PROVIDER)
        );
    }

    private static Stream<Arguments> terminateTransfer_wrongStates() {
        return Stream.of(
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_COMPLETED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_TERMINATED)
        );
    }

    private static Stream<Arguments> download_wrongStates() {
        return Stream.of(
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_TERMINATED),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER),
                Arguments.of(DataTransferMockObjectUtil.TRANSFER_PROCESS_SUSPENDED_PROVIDER)
        );
    }

    private void verifyAuditEvent(AuditEventType eventType, String description) {
        verify(publisher).publishEvent(eventTypeCaptor.capture(), descriptionCaptor.capture(), argCaptorAuditEventDetails.capture());
        assertEquals(eventType, eventTypeCaptor.getValue());
        if (StringUtils.isNotBlank(description)) {
            assertEquals(description, descriptionCaptor.getValue());
        }
        assertNotNull(argCaptorAuditEventDetails.getValue());
    }

    private static Stream<Arguments> tck_supportedStates() {
        return Stream.of(
                Arguments.of("STARTED", "startTransfer"),
                Arguments.of("COMPLETED", "completeTransfer"),
                Arguments.of("SUSPENDED", "suspendTransfer"),
                Arguments.of("TERMINATED", "terminateTransfer")
        );
    }

    // ---------------------------------------------------------------- tenant isolation

    private static final String OWN_TENANT = "tenant-a";
    private static final String OTHER_TENANT_TRANSFER_ID = "urn:uuid:transfer-of-tenant-b";

    @Test
    @DisplayName("Find transfer processes - filtered by the current tenant; a caller tenantId filter is replaced")
    public void findDataTransfers_scopedToTenant() {
        when(transferProcessRepository.findWithDynamicFilters(anyMap(), eq(TransferProcess.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        TenantContextHolder.setTenantId(OWN_TENANT);
        try {
            apiService.findDataTransfers(Map.of("state", "STARTED", "tenantId", "tenant-b"), pageable);
        } finally {
            TenantContextHolder.clear();
        }

        verify(transferProcessRepository).findWithDynamicFilters(
                eq(Map.of("state", "STARTED", "tenantId", OWN_TENANT)), eq(TransferProcess.class), eq(pageable));
    }

    @Test
    @DisplayName("Find transfer process by id - own tenant's process is found")
    public void findTransferProcessById_ownTenant_found() {
        TransferProcess own = DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED;
        when(transferProcessRepository.findByIdAndTenantId(own.getId(), OWN_TENANT)).thenReturn(Optional.of(own));

        TenantContextHolder.setTenantId(OWN_TENANT);
        try {
            assertEquals(own, apiService.findTransferProcessById(own.getId()));
        } finally {
            TenantContextHolder.clear();
        }
        verify(transferProcessRepository, never()).findById(anyString());
    }

    @Test
    @DisplayName("Every action on another tenant's transfer process fails before anything is saved, sent or stored")
    public void actions_onOtherTenantTransfer_rejectedWithoutSideEffects() {
        when(transferProcessRepository.findByIdAndTenantId(OTHER_TENANT_TRANSFER_ID, OWN_TENANT)).thenReturn(Optional.empty());
        DataTransferRequest request = new DataTransferRequest(OTHER_TENANT_TRANSFER_ID, DataTransferFormat.HTTP_PULL.format(), null);

        List<Executable> actions = List.of(
                () -> apiService.findTransferProcessById(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.requestTransfer(request),
                () -> apiService.startTransfer(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.completeTransfer(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.suspendTransfer(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.terminateTransfer(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.downloadData(OTHER_TENANT_TRANSFER_ID),
                () -> apiService.viewData(OTHER_TENANT_TRANSFER_ID));

        TenantContextHolder.setTenantId(OWN_TENANT);
        try {
            for (Executable action : actions) {
                DataTransferAPIException ex = assertThrows(DataTransferAPIException.class, action);
                assertTrue(ex.getMessage().contains("not found"));
            }
        } finally {
            TenantContextHolder.clear();
        }

        verify(transferProcessRepository, times(actions.size())).findByIdAndTenantId(OTHER_TENANT_TRANSFER_ID, OWN_TENANT);
        verify(transferProcessRepository, never()).findById(anyString());
        verify(transferProcessRepository, never()).save(any(TransferProcess.class));
        verifyNoInteractions(okHttpRestClient, s3ClientService, transferStrategyFactory);
    }

    private TransferProcess providerHttpPullRequested() {
        return TransferProcess.Builder.newInstance()
                .id("urn:uuid:" + UUID.randomUUID())
                .consumerPid(DataTransferMockObjectUtil.CONSUMER_PID)
                .providerPid(DataTransferMockObjectUtil.PROVIDER_PID)
                .agreementId(DataTransferMockObjectUtil.AGREEMENT_ID)
                .callbackAddress(DataTransferMockObjectUtil.CALLBACK_ADDRESS)
                .datasetId(DataTransferMockObjectUtil.DATASET_ID)
                .format(DataTransferFormat.HTTP_PULL.format())
                .role(IConstants.ROLE_PROVIDER)
                .tenantId(DataTransferMockObjectUtil.TENANT_ID)
                .state(TransferState.REQUESTED)
                .build();
    }

    private TransferProcess providerHttpPushRequested() {
        return TransferProcess.Builder.newInstance()
                .id("urn:uuid:" + UUID.randomUUID())
                .consumerPid(DataTransferMockObjectUtil.CONSUMER_PID)
                .providerPid(DataTransferMockObjectUtil.PROVIDER_PID)
                .agreementId(DataTransferMockObjectUtil.AGREEMENT_ID)
                .callbackAddress(DataTransferMockObjectUtil.CALLBACK_ADDRESS)
                .datasetId(DataTransferMockObjectUtil.DATASET_ID)
                .format(DataTransferFormat.HTTP_PUSH.format())
                .role(IConstants.ROLE_PROVIDER)
                .tenantId(DataTransferMockObjectUtil.TENANT_ID)
                .state(TransferState.REQUESTED)
                .build();
    }

    private TransferProcess providerHttpPushStarted() {
        return TransferProcess.Builder.newInstance()
                .id("urn:uuid:" + UUID.randomUUID())
                .consumerPid(DataTransferMockObjectUtil.CONSUMER_PID)
                .providerPid(DataTransferMockObjectUtil.PROVIDER_PID)
                .agreementId(DataTransferMockObjectUtil.AGREEMENT_ID)
                .callbackAddress(DataTransferMockObjectUtil.CALLBACK_ADDRESS)
                .datasetId(DataTransferMockObjectUtil.DATASET_ID)
                .format(DataTransferFormat.HTTP_PUSH.format())
                .role(IConstants.ROLE_PROVIDER)
                .tenantId(DataTransferMockObjectUtil.TENANT_ID)
                .state(TransferState.STARTED)
                .build();
    }

    private TransferProcess consumerHttpPullStarted() {
        return TransferProcess.Builder.newInstance()
                .id("urn:uuid:" + UUID.randomUUID())
                .consumerPid(DataTransferMockObjectUtil.CONSUMER_PID)
                .providerPid(DataTransferMockObjectUtil.PROVIDER_PID)
                .agreementId(DataTransferMockObjectUtil.AGREEMENT_ID)
                .callbackAddress(DataTransferMockObjectUtil.CALLBACK_ADDRESS)
                .datasetId(DataTransferMockObjectUtil.DATASET_ID)
                .format(DataTransferFormat.HTTP_PULL.format())
                .role(IConstants.ROLE_CONSUMER)
                .tenantId(DataTransferMockObjectUtil.TENANT_ID)
                .state(TransferState.STARTED)
                .build();
    }

    private void stubProviderPolicyAllow(String agreementId) {
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.success(
                PolicyEnforcementResult.allow("Agreement enforcement is valid"), "Agreement enforcement is ok");
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + agreementId + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));
    }

    private void stubProviderPolicyDeny(String agreementId, String reason) {
        GenericApiResponse<PolicyEnforcementResult> internalResponse = GenericApiResponse.error(
                PolicyEnforcementResult.deny(reason), reason);
        when(usageControlProperties.usageControlEnabled()).thenReturn(true);
        when(okHttpRestClient.sendInternalRequest(
                eq(ApiEndpoints.INTERNAL_AGREEMENTS_V1 + "/" + agreementId + "/enforce?skipCount=true"),
                eq(HttpMethod.POST), isNull()))
                .thenReturn(TransferSerializer.serializePlain(internalResponse));
    }
}
