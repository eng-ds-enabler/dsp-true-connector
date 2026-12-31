# Demo request tracker

| # | Request | Status | Notes |
|---|---|---|---|
| 1 | Create a local multitenant DCP Compose setup | Done | `docker-compose-dcp.yml`; CI Compose remains unchanged. |
| 2 | Provide connector and issuer health URLs | Done | Connector: `http://localhost:8080/actuator/health`; issuer: `http://localhost:8084/actuator/health`. |
| 3 | Diagnose the UI redirect on port 4200 | Done | Current server response is 200; an earlier config returned a permanent redirect. |
| 4 | Add a demo seed with EngineeringA and EngineeringB and Postman credential-request flows for both tenants | Done | `initial_data.json` includes tenant admins and EngineeringB's provider catalog/artifact. Credential issuance is separate from the repeatable catalog, negotiation, and HTTP-PULL test. The latest repeatable Newman run passed 12 requests with no failures. |

## Fresh EngineeringA publish and dual-transfer run

`fresh-engineering-a-publish-and-transfer.postman_collection.json` creates a
new EngineeringA catalog, data service, PULL and PUSH distributions, dataset,
and artifact from `fresh-engineering-a-transfer-artifact.json`. It generates
UUID identifiers, checks each API resource ID is absent before creating it,
and compares the uploaded artifact ID with the pre-run artifact snapshot.

The collection issues a fresh `MembershipCredential` to both EngineeringA and
EngineeringB, so neither side relies on a pre-existing credential when
authenticating negotiation callbacks. It discovers the issuer-supported
credential ID from metadata, then runs separate negotiations and transfers for
HTTP-PULL and HTTP-PUSH using the new EngineeringA dataset. It uses the seeded
tenant accounts and issuer service for authentication, but does not reuse
seeded catalogs, datasets, artifacts, or credentials.

This collection requires the clean demo seed, where EngineeringA has no
catalog. It stops before writing if EngineeringA already has one rather than
reusing or modifying it. The created data, credential, and transfers are left
in place; restore a clean seed before another run.

```bash
cd local-dcp-tenant-demo
docker compose -f docker-compose-dcp.yml up -d --wait
newman run fresh-engineering-a-publish-and-transfer.postman_collection.json --delay-request 1000 --bail
```

The collection's `dcpHost` variable defaults to `172.17.0.1`. If you override
`DCP_HOST`, update that variable and both tenant participant DIDs in
`initial_data.json`.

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

## Repeatable negotiation and transfer tests


After both tenant credentials have been issued, run
`cross-tenant-negotiation-transfer-http-pull.postman_collection.json` or
`cross-tenant-negotiation-transfer-http-push.postman_collection.json` as often
as needed. Each collection starts with an `OrganizationCredential trust
rejection checks` folder. It logs in both admins, issues a new
`OrganizationCredential` for each tenant, and verifies that both holders reject
delivery from the issuer (the approval requests return HTTP 500 because neither
connector trusts this credential type). It then verifies that EngineeringA
cannot fetch EngineeringB's catalog and EngineeringB cannot fetch
EngineeringA's catalog with the rejected credential (both requests return
HTTP 401 because the protocol authentication handler maps the empty
presentation to an unauthorized response). Run that folder alone with:

```bash
newman run cross-tenant-negotiation-transfer-http-pull.postman_collection.json \
  --folder "OrganizationCredential trust rejection checks" --delay-request 1000
```

Replace the collection filename with the HTTP-PUSH collection to run the same
checks there. After the rejection folder, the existing successful flow logs in
the tenant admins, generates a fresh EngineeringA Holder token scoped to
`MembershipCredential`, fetches EngineeringB's catalog, then uses the returned
dataset, Offer, and DataService endpoint to negotiate and transfer. The
successful flow still requires the MembershipCredentials issued above.

The HTTP-PULL successful transfer folder executes these requests in order:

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

The HTTP-PUSH collection runs the same sequence and checks, but request 8 uses
`HttpData-PUSH`. The provider pushes the artifact directly into the consumer's
bucket using temporary, object-scoped credentials; the final request downloads
the artifact from that bucket.

With the demo services running, run:

```bash
cd local-dcp-tenant-demo
docker compose -f docker-compose-dcp.yml up -d --wait
newman run cross-tenant-negotiation-transfer-http-pull.postman_collection.json --delay-request 1000
```

For HTTP-PUSH, run the matching collection instead:

```bash
cd local-dcp-tenant-demo
docker compose -f docker-compose-dcp.yml up -d --wait
newman run cross-tenant-negotiation-transfer-http-push.postman_collection.json --delay-request 1000
```

The seed participant DIDs match the Compose default `DCP_HOST=172.17.0.1`. If
you override `DCP_HOST`, update both tenant `participantId` values in
`initial_data.json` and the `providerDid` and `consumerDid` variables in both
cross-tenant collections. For the fresh-data collection, also update its
`dcpHost` variable.
The DataService endpoint is taken from the catalog response. Each run of the
cross-tenant collections creates a new negotiation and transfer in the
`true_connector_demo` database.
