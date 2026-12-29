# Demo request tracker

| # | Request | Status | Notes |
|---|---|---|---|
| 1 | Create a local multitenant DCP Compose setup | Done | `docker-compose-dcp.yml`; CI Compose remains unchanged. |
| 2 | Provide connector and issuer health URLs | Done | Connector: `http://localhost:8080/actuator/health`; issuer: `http://localhost:8084/actuator/health`. |
| 3 | Diagnose the UI redirect on port 4200 | Done | Current server response is 200; an earlier config returned a permanent redirect. |
| 4 | Add a demo seed with EngineeringA and EngineeringB and Postman credential-request flows for both tenants | Done | `initial_data.json` includes tenant admins and EngineeringB's provider catalog/artifact. Credential issuance is separate from the repeatable catalog, negotiation, and HTTP-PULL test. The latest repeatable Newman run passed 12 requests with no failures. |

## One-time credential issuance

Run `dcp-credential-issuance.postman_collection.json` once after loading the
demo seed (or whenever the tenant credentials need to be reissued). It contains
separate EngineeringA and EngineeringB folders. Each folder runs:

| # | Request | Method and URL | Purpose |
|---|---|---|---|
| 1 | Login tenant admin | `POST http://localhost:8080/api/v1/auth/login` | Logs in as `admin@mail.com` for EngineeringA or `admin-b@mail.com` for EngineeringB; saves that tenant admin's JWT. The demo password is `password`. |
| 2 | Generate Holder token | `POST http://localhost:8080/api/dev/token/generate/token` | Uses the admin JWT to request a Holder Self-Issued ID Token for issuer DID `did:web:dcp-issuer%3A8084:issuer`, scoped to `MembershipCredential`. |
| 3 | Request MembershipCredential | `POST http://localhost:8084/issuer/credentials` | Sends a DCP 1.0 `CredentialRequestMessage` with the Holder token and saves the request ID from the `Location` header. |
| 4 | Approve credential request | `POST http://localhost:8084/api/issuer/requests/{requestId}/approve` | Uses HTTP Basic (`issuer-admin` / `issuer-admin-ci-password`) and verifies the request is `ISSUED`. |

```bash
cd local-dcp-tenant-demo
newman run dcp-credential-issuance.postman_collection.json --delay-request 1000
```

## Repeatable negotiation and transfer test

After both tenant credentials have been issued, run
`cross-tenant-negotiation-transfer.postman_collection.json` as often as needed.
It logs in both tenant admins, generates a fresh EngineeringA Holder token,
fetches EngineeringB's catalog, then uses the returned dataset, Offer, and
DataService endpoint to negotiate and transfer. It does not request or issue
credentials. The Catalog request is the first DSP protocol request on each run.

The collection executes these requests in order:

| # | Request | Method and URL | Purpose |
|---|---|---|---|
| 1 | EngineeringA - Login tenant admin | `POST http://localhost:8080/api/v1/auth/login` | Saves EngineeringA's admin JWT. |
| 2 | EngineeringB - Login tenant admin | `POST http://localhost:8080/api/v1/auth/login` | Saves EngineeringB's admin JWT. |
| 3 | Generate EngineeringA Holder token for EngineeringB | `POST http://localhost:8080/api/dev/token/generate/token` | Saves a fresh Holder token for the provider participant DID. |
| 4 | Fetch EngineeringB catalog | `POST http://localhost:8080/engineering-b/catalog/request` | Gets the dataset, Offer, and DataService endpoint dynamically and saves their identifiers. |
| 5 | Start cross-tenant contract negotiation | `POST http://localhost:8080/api/v1/negotiations/request` | EngineeringA negotiates using the Offer returned by the catalog. |
| 6 | Wait for EngineeringA negotiation to finalize | `GET http://localhost:8080/api/v1/negotiations/{consumerNegotiationId}` | Polls until `FINALIZED` and captures the agreement ID. |
| 7 | Wait for initialized EngineeringA transfer process | `GET http://localhost:8080/api/v1/transfers?role=consumer&agreementId={agreementId}` | Polls until the consumer transfer is `INITIALIZED`. |
| 8 | Request HTTP-PULL transfer | `POST http://localhost:8080/api/v1/transfers` | Starts `HttpData-PULL` for the initialized consumer process. |
| 9 | Wait for EngineeringA transfer to complete | `GET http://localhost:8080/api/v1/transfers/{transferProcessId}` | Polls until the consumer transfer is `COMPLETED`. |
| 10 | Confirm EngineeringB transfer is completed | `GET http://localhost:8080/api/v1/transfers?role=provider&agreementId={agreementId}` | Verifies the provider-side transfer is `COMPLETED`. |
| 11 | Get EngineeringA presigned artifact URL | `GET http://localhost:8080/api/v1/transfers/{transferProcessId}/view` | Gets the consumer bucket's presigned download URL. |
| 12 | Download and verify EngineeringB employee artifact | `GET {presignedUrl}` | Downloads the employee JSON and verifies the `John Doe` payload. For Newman on WSL, maps the signed host to `localhost:9000` while preserving the signed `Host` header. |

With the demo services running, run:

```bash
cd local-dcp-tenant-demo
docker compose -f docker-compose-dcp.yml up -d --wait
newman run cross-tenant-negotiation-transfer.postman_collection.json --delay-request 1000
```

The seed participant DIDs match the Compose default `DCP_HOST=172.17.0.1`. If
you override `DCP_HOST`, update both tenant `participantId` values in
`initial_data.json` and the repeatable collection's `providerDid` variable. The
DataService endpoint is taken from the catalog response. Each repeatable run
creates a new negotiation and transfer in the `true_connector_demo` database.
