# Sequence Diagram — Cross-Tenant Negotiation and HTTP-PUSH

End-to-end infrastructure trace for `cross-tenant-negotiation-transfer-http-push.postman_collection.json` running on the `local-dcp-tenant-demo/docker-compose-dcp.yml` stack.

> **Deployment topology:** `AuthAPI`, `EngA_DSP`, `EngB_DSP`, and `AutoExec` all run inside the single multitenant `connector-a` container (`http://localhost:8080`, externally `http://172.17.0.1:8080`). `Issuer` (`dcp-issuer:8084` / `localhost:8084`), `Mongo` (`mongodb:27017` hosting `true_connector_demo` and `issuer_db`), and `RustFS` (`s3storage:9000` internal, `172.17.0.1:9000` presigned/external endpoint override, `localhost:9000` host download) are separate containers on the `dcp-demo` Docker bridge network. Both tenants (`engineering-a` and `engineering-b`) have `automaticNegotiation=true`, `automaticTransfer=true`, and dedicated buckets (`dsp-true-connector-a` / `dsp-true-connector-b`).
>
> **Prerequisite:** Both tenants already hold issued `MembershipCredential` VCs in `true_connector_demo` (from `dcp-credential-issuance.postman_collection.json`). Only `MembershipCredential` and `VerifiableCredential` are configured under `dcp.trusted-issuers.*`; `OrganizationCredential` is intentionally absent.

```mermaid
%%{init: {"theme": "base", "themeVariables": {"darkMode": false, "background": "#ffffff", "primaryColor": "#ffffff", "primaryTextColor": "#000000", "primaryBorderColor": "#000000", "secondaryColor": "#f4f4f4", "tertiaryColor": "#ffffff", "textColor": "#000000", "lineColor": "#000000", "actorBkg": "#f4f4f4", "actorBorder": "#000000", "actorTextColor": "#000000", "actorLineColor": "#000000", "signalColor": "#000000", "signalTextColor": "#000000", "labelBoxBkgColor": "#f4f4f4", "labelBoxBorderColor": "#000000", "labelTextColor": "#000000", "loopTextColor": "#000000", "noteBkgColor": "#f5f5f5", "noteBorderColor": "#000000", "noteTextColor": "#000000", "activationBkgColor": "#e0e0e0", "activationBorderColor": "#000000", "sequenceNumberColor": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant Client as Postman / Newman
    participant AuthAPI as Connector Admin & Dev API<br/>(connector-a /api/**<br/>ApiTenantContextFilter)
    participant EngA_DSP as Tenant engineering-a<br/>(/{engineering-a}/**<br/>TenantParticipantContextFilter<br/>DcpAuthenticationFilter)
    participant EngB_DSP as Tenant engineering-b<br/>(/{engineering-b}/**<br/>TenantParticipantContextFilter<br/>DcpAuthenticationFilter)
    participant AutoExec as Async Events & Strategies<br/>(AutoNegotiation / AutoTransfer<br/>HttpPushTransferStrategy)
    participant Issuer as dcp-issuer<br/>(port 8084)
    participant Mongo as MongoDB<br/>(true_connector_demo<br/>& issuer_db)
    participant RustFS as RustFS S3 & IAM<br/>(buckets a & b)

    %% =========================================================
    %% FOLDER 1: OrganizationCredential trust rejection checks
    %% =========================================================
    rect rgb(255, 240, 240)
        Note over Client,RustFS: Folder 1 — OrganizationCredential trust rejection checks

        Client->>AuthAPI: POST /api/v1/auth/login (admin@mail.com / password)
        AuthAPI->>Mongo: Lookup User (tenantId=engineering-a)
        Mongo-->>AuthAPI: User record (ROLE_ADMIN, engineering-a)
        AuthAPI-->>Client: 200 OK {access_token: adminTokenEngineeringA}

        Client->>AuthAPI: POST /api/v1/auth/login (admin-b@mail.com / password)
        AuthAPI->>Mongo: Lookup User (tenantId=engineering-b)
        Mongo-->>AuthAPI: User record (ROLE_ADMIN, engineering-b)
        AuthAPI-->>Client: 200 OK {access_token: adminTokenEngineeringB}

        Note over Client,Issuer: 1a. EngineeringA OrganizationCredential rejected by Holder
        Client->>AuthAPI: POST /api/dev/token/generate/token<br/>(Bearer adminTokenEngineeringA, aud=issuerDid, scope=OrganizationCredential)
        AuthAPI->>AuthAPI: TokenGeneratorAPIController signs Self-Issued ID Token<br/>with engineering-a key (nested access token)
        AuthAPI-->>Client: 200 OK {access_token: issuerHolderTokenEngineeringA}

        Client->>Issuer: POST /issuer/credentials<br/>(Bearer issuerHolderTokenEngineeringA, CredentialRequestMessage)
        Issuer->>EngA_DSP: Resolve engineering-a DID document (did:web:172.17.0.1%3A8080:engineering-a)
        EngA_DSP-->>Issuer: DID Document (public key & CredentialService=/dcp)
        Issuer->>Mongo: Save credential request (issuer_db)
        Mongo-->>Issuer: Saved requestId
        Issuer-->>Client: 201 Created (Location: .../requests/{organizationRequestIdEngineeringA})

        Client->>Issuer: POST /api/issuer/requests/{organizationRequestIdEngineeringA}/approve<br/>(Basic issuer-admin)
        Issuer->>Mongo: Load request & issue OrganizationCredential JWT (issuer_db)
        Issuer->>EngA_DSP: POST /engineering-a/dcp/credentials<br/>(Bearer issuer SI-ID token, status=ISSUED, OrganizationCredential)
        EngA_DSP->>EngA_DSP: DcpController -> HolderService.authorizeIssuer()<br/>(validates issuer SI-ID token & access token)
        EngA_DSP->>EngA_DSP: HolderService.processIssuedCredentials()<br/>issuerTrustService.isTrusted("OrganizationCredential", issuerDid) == false
        EngA_DSP-->>Issuer: 400 Bad Request ("No valid credentials could be saved")
        Issuer-->>Client: 500 Internal Server Error

        Note over Client,Issuer: 1b. EngineeringB OrganizationCredential rejected by Holder
        Client->>AuthAPI: POST /api/dev/token/generate/token<br/>(Bearer adminTokenEngineeringB, aud=issuerDid, scope=OrganizationCredential)
        AuthAPI-->>Client: 200 OK {access_token: issuerHolderTokenEngineeringB}

        Client->>Issuer: POST /issuer/credentials<br/>(Bearer issuerHolderTokenEngineeringB, CredentialRequestMessage)
        Issuer->>EngB_DSP: Resolve engineering-b DID document (did:web:172.17.0.1%3A8080:engineering-b)
        EngB_DSP-->>Issuer: DID Document (public key & CredentialService=/dcp)
        Issuer->>Mongo: Save credential request (issuer_db)
        Issuer-->>Client: 201 Created (Location: .../requests/{organizationRequestIdEngineeringB})

        Client->>Issuer: POST /api/issuer/requests/{organizationRequestIdEngineeringB}/approve<br/>(Basic issuer-admin)
        Issuer->>Mongo: Load request & issue OrganizationCredential JWT (issuer_db)
        Issuer->>EngB_DSP: POST /engineering-b/dcp/credentials<br/>(Bearer issuer SI-ID token, status=ISSUED, OrganizationCredential)
        EngB_DSP->>EngB_DSP: HolderService.processIssuedCredentials()<br/>issuerTrustService.isTrusted("OrganizationCredential", issuerDid) == false
        EngB_DSP-->>Issuer: 400 Bad Request ("No valid credentials could be saved")
        Issuer-->>Client: 500 Internal Server Error

        Note over Client,EngB_DSP: 1c. Bidirectional catalog rejection with untrusted OrganizationCredential
        Client->>AuthAPI: POST /api/dev/token/generate/token<br/>(Bearer adminTokenEngineeringA, aud=providerDid,<br/>scope=org.eclipse.dspace.dcp.vc.type:OrganizationCredential)
        AuthAPI-->>Client: 200 OK {access_token: untrustedCredentialTokenEngineeringA}

        Client->>EngB_DSP: POST /engineering-b/catalog/request<br/>(Bearer untrustedCredentialTokenEngineeringA, CatalogRequestMessage)
        EngB_DSP->>EngB_DSP: DcpAuthenticationFilter -> VerifierService<br/>(validates SI-ID token, resolves engineering-a DID doc)
        EngB_DSP->>EngA_DSP: POST /engineering-a/dcp/presentations/query<br/>(Verifier SI-ID token + nested access token, scope=OrganizationCredential)
        EngA_DSP->>Mongo: Query VCs for engineering-a (type=OrganizationCredential)
        Mongo-->>EngA_DSP: Empty result
        EngA_DSP-->>EngB_DSP: 200 OK {presentation: []}
        EngB_DSP->>EngB_DSP: VerifierService rejects empty presentation
        EngB_DSP-->>Client: 401 Unauthorized

        Client->>AuthAPI: POST /api/dev/token/generate/token<br/>(Bearer adminTokenEngineeringB, aud=consumerDid,<br/>scope=org.eclipse.dspace.dcp.vc.type:OrganizationCredential)
        AuthAPI-->>Client: 200 OK {access_token: untrustedCredentialTokenEngineeringB}

        Client->>EngA_DSP: POST /engineering-a/catalog/request<br/>(Bearer untrustedCredentialTokenEngineeringB, CatalogRequestMessage)
        EngA_DSP->>EngB_DSP: POST /engineering-b/dcp/presentations/query<br/>(Verifier SI-ID token + nested access token, scope=OrganizationCredential)
        EngB_DSP->>Mongo: Query VCs for engineering-b (type=OrganizationCredential)
        Mongo-->>EngB_DSP: Empty result
        EngB_DSP-->>EngA_DSP: 200 OK {presentation: []}
        EngA_DSP->>EngA_DSP: VerifierService rejects empty presentation
        EngA_DSP-->>Client: 401 Unauthorized
    end

    %% =========================================================
    %% FOLDER 2: EngineeringA consumer -> EngineeringB provider (HTTP-PUSH)
    %% =========================================================
    rect rgb(235, 248, 255)
        Note over Client,RustFS: Folder 2 — Auth & Catalog discovery (MembershipCredential)

        Client->>AuthAPI: POST /api/v1/auth/login (admin@mail.com / password)
        AuthAPI-->>Client: 200 OK {access_token: adminTokenEngineeringA}

        Client->>AuthAPI: POST /api/v1/auth/login (admin-b@mail.com / password)
        AuthAPI-->>Client: 200 OK {access_token: adminTokenEngineeringB}

        Client->>AuthAPI: POST /api/dev/token/generate/token<br/>(Bearer adminTokenEngineeringA, aud=providerDid, scope=MembershipCredential)
        AuthAPI-->>Client: 200 OK {access_token: catalogTokenEngineeringA}

        Client->>EngB_DSP: POST /engineering-b/catalog/request<br/>(Bearer catalogTokenEngineeringA, CatalogRequestMessage)
        EngB_DSP->>EngB_DSP: TenantParticipantContextFilter sets tenantId=engineering-b<br/>DcpAuthenticationFilter -> VerifierService validates SI-ID token
        EngB_DSP->>EngA_DSP: POST /engineering-a/dcp/presentations/query<br/>(Verifier SI-ID token + nested access token, scope=MembershipCredential)
        EngA_DSP->>Mongo: Load engineering-a MembershipCredential
        Mongo-->>EngA_DSP: MembershipCredential VC
        EngA_DSP-->>EngB_DSP: 200 OK {presentation: [VP with MembershipCredential]}
        EngB_DSP->>EngB_DSP: VerifierService checks VP, expiry, issuer trust<br/>(dcp.trusted-issuers.MembershipCredential matches dcp-issuer)
        EngB_DSP->>Mongo: CatalogService.getCatalog() (tenantId=engineering-b)
        Mongo-->>EngB_DSP: Catalog, Dataset, Offer, DataService (endpointURL)
        EngB_DSP->>RustFS: listFiles(bucket=dsp-true-connector-b)
        RustFS-->>EngB_DSP: Object keys incl. providerDatasetId
        EngB_DSP-->>Client: 200 OK Catalog JSON-LD<br/>(captures providerDatasetId, providerOfferId, providerProtocolEndpoint)
    end

    rect rgb(240, 255, 240)
        Note over Client,RustFS: Folder 2 — Cross-tenant contract negotiation (automaticNegotiation=true)

        Client->>AuthAPI: POST /api/v1/negotiations/request<br/>(Bearer adminTokenEngineeringA, Forward-To=providerProtocolEndpoint, offer)
        AuthAPI->>Mongo: Save consumer ContractNegotiation (state=REQUESTED, tenant=engineering-a)
        AuthAPI->>EngB_DSP: POST /engineering-b/negotiations/request<br/>(ContractRequestMessage, DCP SI-ID token + MembershipCredential VP)
        EngB_DSP->>EngA_DSP: DCP presentation query (MembershipCredential)
        EngA_DSP-->>EngB_DSP: Valid VP
        EngB_DSP->>Mongo: Save provider ContractNegotiation (state=REQUESTED, tenant=engineering-b)
        EngB_DSP-->>AutoExec: Publish AutoNegotiationAgreedEvent
        EngB_DSP-->>AuthAPI: 201 Created (ContractNegotiation with providerPid)
        AuthAPI-->>Client: 200 OK {data: {@id: consumerNegotiationId}}

        par Async automatic negotiation progression
            AutoExec->>EngA_DSP: POST /engineering-a/consumer/negotiations/{consumerPid}/agreement<br/>(ContractAgreementMessage, DCP auth w/ MembershipCredential VP)
            EngA_DSP->>Mongo: Save consumer CN (state=AGREED)
            EngA_DSP-->>AutoExec: Publish AutoNegotiationVerifyEvent
            EngA_DSP-->>AutoExec: 200 OK

            AutoExec->>EngB_DSP: POST /engineering-b/negotiations/{providerPid}/agreement/verification<br/>(ContractAgreementVerificationMessage, DCP auth)
            EngB_DSP->>Mongo: Save provider CN (state=VERIFIED)
            EngB_DSP-->>AutoExec: Publish AutoNegotiationFinalizeEvent
            EngB_DSP-->>AutoExec: 200 OK

            AutoExec->>EngA_DSP: POST /engineering-a/consumer/negotiations/{consumerPid}/events<br/>(ContractNegotiationEventMessage: FINALIZED, DCP auth)
            EngA_DSP->>Mongo: Save consumer CN (state=FINALIZED) & PolicyEnforcement
            EngA_DSP-->>AutoExec: Publish InitializeTransferProcess (ROLE_CONSUMER, engineering-a)
            EngA_DSP-->>AutoExec: 200 OK
            AutoExec->>Mongo: Save provider CN (state=FINALIZED) & PolicyEnforcement
            AutoExec->>Mongo: Save provider TransferProcess (state=INITIALIZED, engineering-b)
            AutoExec->>Mongo: Save consumer TransferProcess (state=INITIALIZED, engineering-a)
        and Client polling
            loop Up to 60 polls
                Client->>AuthAPI: GET /api/v1/negotiations/{consumerNegotiationId}<br/>(Bearer adminTokenEngineeringA)
                AuthAPI->>Mongo: Find CN (tenant=engineering-a)
                Mongo-->>AuthAPI: CN state
                AuthAPI-->>Client: 200 OK (waits until state=FINALIZED, captures agreementId)
            end

            loop Up to 60 polls
                Client->>AuthAPI: GET /api/v1/transfers?role=consumer&agreementId={agreementId}<br/>(Bearer adminTokenEngineeringA)
                AuthAPI->>Mongo: Find TransferProcess (tenant=engineering-a)
                Mongo-->>AuthAPI: TransferProcess list
                AuthAPI-->>Client: 200 OK (captures consumerTransferProcessId, state=INITIALIZED)
            end
        end
    end

    rect rgb(255, 250, 230)
        Note over Client,RustFS: Folder 2 — HTTP-PUSH data transfer (temp IAM user + automaticTransfer=true)

        Client->>AuthAPI: POST /api/v1/transfers<br/>(Bearer adminTokenEngineeringA, transferProcessId, format=HttpData-PUSH)
        AuthAPI->>AuthAPI: TemporaryBucketUserService.createTemporaryUser()<br/>(accessKey=TempUser-*, random secretKey)
        AuthAPI->>RustFS: IAM createUser(TempUser-*) + attachTemporaryPolicy<br/>(temp-tp-policy-{id}: s3:PutObject only on dsp-true-connector-a/{consumerTPId})
        RustFS-->>AuthAPI: IAM user & policy ready
        AuthAPI->>Mongo: Save TemporaryBucketUser (temporary_bucket_users, secretKey encrypted)
        AuthAPI->>EngB_DSP: POST /engineering-b/transfers/request<br/>(TransferRequestMessage, format=HttpData-PUSH,<br/>dataAddress.endpointProperties: bucket, region, objectKey, TempUser creds,<br/>endpointOverride=http://172.17.0.1:9000, DCP auth)
        EngB_DSP->>Mongo: Save provider TransferProcess (state=REQUESTED, secretKey encrypted)
        EngB_DSP-->>AutoExec: Publish AutoTransferStartEvent (provider TP id)
        EngB_DSP-->>AuthAPI: 201 Created (TransferProcess w/ providerPid)
        AuthAPI->>Mongo: Save consumer TransferProcess (state=REQUESTED, engineering-a)
        AuthAPI-->>Client: 200 OK

        par Async HTTP-PUSH execution (provider-driven)
            AutoExec->>AutoExec: AutomaticDataTransferService.processStart()<br/>-> DataTransferAPIService.startTransfer()
            AutoExec->>Mongo: Enforce provider policy
            AutoExec->>EngA_DSP: POST /engineering-a/consumer/transfers/{consumerPid}/start<br/>(TransferStartMessage w/ dataAddress, DCP auth)
            EngA_DSP->>Mongo: Save consumer TransferProcess (state=STARTED)<br/>(no AutoTransferDownloadEvent fired for HttpData-PUSH)
            EngA_DSP-->>AutoExec: 200 OK
            AutoExec->>Mongo: Save provider TransferProcess (state=STARTED)

            AutoExec->>AutoExec: processStart() chains processDownload()<br/>-> downloadData() -> HttpPushTransferStrategy.transfer()
            AutoExec->>Mongo: Set isDownloadInProgress=true (optimistic lock) & provider policyCheck
            AutoExec->>AutoExec: Decrypt consumer temp secretKey via FieldEncryptionService
            AutoExec->>RustFS: generateGetPresignedUrl(bucket=dsp-true-connector-b,<br/>key=datasetId, duration=1d, endpoint=172.17.0.1:9000)
            RustFS-->>AutoExec: Presigned GET URL
            AutoExec->>RustFS: HTTP GET presigned GET URL<br/>(from dsp-true-connector-b, key=datasetId)
            RustFS-->>AutoExec: 200 OK (ENG employee.json stream)
            AutoExec->>RustFS: S3 PutObject (endpoint=http://172.17.0.1:9000,<br/>bucket=dsp-true-connector-a, key=consumerTPId, TempUser-* creds)
            RustFS-->>AutoExec: 200 OK (ETag)
            AutoExec->>Mongo: Save provider TransferProcess (isDownloaded=true, dataId=providerTPId)

            AutoExec->>EngA_DSP: POST /engineering-a/consumer/transfers/{consumerPid}/completion<br/>(TransferCompletionMessage, DCP auth w/ tenantId=engineering-b)
            EngA_DSP->>Mongo: Save consumer TransferProcess (state=COMPLETED, isDownloaded=true)
            EngA_DSP->>RustFS: TemporaryBucketUserService.deleteTemporaryUser()<br/>(deleteUser TempUser-*, then deletePolicy temp-tp-policy-{id})
            EngA_DSP->>Mongo: Delete TemporaryBucketUser doc (temporary_bucket_users)
            EngA_DSP-->>AutoExec: 200 OK
            AutoExec->>Mongo: Save provider TransferProcess (state=COMPLETED)
        and Client polling
            loop Up to 60 polls
                Client->>AuthAPI: GET /api/v1/transfers/{consumerTransferProcessId}<br/>(Bearer adminTokenEngineeringA)
                AuthAPI->>Mongo: Find consumer TransferProcess
                Mongo-->>AuthAPI: TransferProcess state
                AuthAPI-->>Client: 200 OK (waits until state=COMPLETED)
            end
        end

        Client->>AuthAPI: GET /api/v1/transfers?role=provider&agreementId={agreementId}<br/>(Bearer adminTokenEngineeringB)
        AuthAPI->>Mongo: Find provider TransferProcess (tenant=engineering-b)
        Mongo-->>AuthAPI: TransferProcess (state=COMPLETED)
        AuthAPI-->>Client: 200 OK (asserts provider state=COMPLETED)
    end

    rect rgb(245, 240, 255)
        Note over Client,RustFS: Folder 2 — Consumer artifact verification

        Client->>AuthAPI: GET /api/v1/transfers/{consumerTransferProcessId}/view<br/>(Bearer adminTokenEngineeringA)
        AuthAPI->>Mongo: Verify COMPLETED & isDownloaded=true, enforce consumer policy
        AuthAPI->>RustFS: fileExists(bucket=dsp-true-connector-a, key=consumerTransferProcessId)
        RustFS-->>AuthAPI: true
        AuthAPI->>RustFS: generateGetPresignedUrl(bucket=dsp-true-connector-a,<br/>key=consumerTransferProcessId, duration=7d, endpoint=172.17.0.1:9000)
        RustFS-->>AuthAPI: Presigned GET URL
        AuthAPI->>Mongo: Publish ArtifactConsumedEvent (usage count++)
        AuthAPI-->>Client: 200 OK (presignedUrl)

        Note over Client,RustFS: Newman rewrites host to localhost:9000<br/>and preserves signed Host: 172.17.0.1:9000
        Client->>RustFS: GET {presignedUrlLocal} (Header Host: {presignedHost})
        RustFS-->>Client: 200 OK JSON ([0].employee.name == "John Doe")
    end
```
