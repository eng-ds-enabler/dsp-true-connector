# D-ARC-010 — S3 is the only artifact storage and transfer path

## Metadata
- Status: Accepted
- Date: 2026-12-18
- Owner: TRUE Connector team
- Reviewers: —
- Confidence: High
- Supersedes: —
- Superseded by: —
- Tags: s3, data-transfer, artifacts, sftp, removal, security
- Risk Level: Medium

## Context
Three ways to store and deliver artifact data had accumulated in the connector:

- **S3 file artifacts** (`ArtifactType.FILE`): the file is stored in the tenant bucket under the dataset
  ID. HTTP-PULL hands the consumer a presigned S3 GET URL; HTTP-PUSH uploads into the consumer's bucket
  with a temporary, exact-object credential.
- **SFTP**: an embedded Apache SSHD server and client in `data-transfer`, a `SFTP` value in
  `DataTransferFormat`, events that start and stop the server around a transfer, and a management endpoint
  `POST /api/transfer`. `DataTransferStrategyFactory` never registered an SFTP strategy, so no transfer
  with that format ever moved data.
- **External-URL artifacts** (`ArtifactType.EXTERNAL`): the dataset stores a URL and optional
  authorization header. On HTTP-PULL the provider announces its own public `GET /artifacts/{transactionId}`
  route, then fetches the URL and streams the response. That route is gated only by "transfer started and
  agreement valid", not by a credential.

S3 is the supported storage backend for both RustFS and AWS S3. The other two paths add attack surface (an
SSH port, a public proxy route), dependencies to keep free of CVEs, and code that the catalog, transfer,
security and test layers must special-case. For example, the catalog skips its S3 object-exists check for
EXTERNAL datasets. The connector has no production deployment, so no stored data needs to be migrated.
Any change must keep DSP 2025-1 TCK compliance and must not alter the S3 HTTP-PULL and HTTP-PUSH flows.

## Decision
S3 (RustFS or AWS S3) is the only way the connector stores and transfers artifact data. SFTP transfer
support is removed entirely: the server, client, transfer format, events, management endpoint, Apache
SSHD and MINA dependencies and `application.ftp.*` configuration. External-URL artifacts are removed: the
`EXTERNAL` artifact type, the artifact `authorization` field, the dataset API's `url`/`authorization`
inputs, and the provider's public `GET /artifacts/{transactionId}` route with the code only it uses. The
removal is done without migration or a deprecation period.

## Alternatives Considered
- **Keep SFTP and implement it as a real transfer strategy** → rejected because no participant uses it,
  it duplicates what HTTP-PULL and HTTP-PUSH over S3 already provide, and it keeps an SSH listener and four
  SSHD libraries to secure.
- **Keep external-URL artifacts and protect `/artifacts/{transactionId}` with a per-transfer bearer
  token** (closed issue #515) → rejected because it keeps a provider-side proxy and a public data-plane
  route, whereas presigned S3 URLs already give the consumer short-lived, scoped access without the
  connector in the data path.
- **Deprecate both paths first and remove them in a later release** → rejected because there is no
  production deployment and therefore no stored data or external client contract to migrate.

## Rationale
With a single data path, every dataset artifact is an S3 object keyed by the dataset ID. The catalog's
object-exists check, `DataTransferAPIService.startTransfer` and the transfer strategies then apply to
every dataset, without per-type branches. Removing the SFTP server and the `/artifacts` proxy shrinks the
network-exposed surface without changing DSP messages: the provider's `TransferStartMessage` still
carries an HTTP data address, which is now always a presigned S3 URL. The artifact-exists check in
`startTransfer` stays, so a transfer for a dataset without an artifact is still refused. The agreement
enforcement endpoint of the internal call zone ([D-ARC-005](D-ARC-005-internal-call-zone-with-in-memory-key.md))
stays because the consumer's policy check uses it.

## Consequences

### Positive
- One storage and delivery path for both RustFS and AWS S3 ([D-TEC-008](../technical/D-TEC-008-rustfs-s3-storage-backend.md)).
- No embedded SSH server, no FTP port mappings and no public `/artifacts/*` route.
- The Apache SSHD dependencies and the external-download client code are gone.

### Negative
- A dataset can no longer reference data hosted outside the connector's S3 storage; the data must be
  uploaded.
- Provider-side consumption counting existed only on the external-URL route and disappears. For S3
  artifacts the provider never counted or checked the policy before issuing a presigned URL; that gap is
  tracked separately (#527). Consumer-side policy checks and counting are unchanged.
- Clients that send the `url` or `authorization` dataset parts, such as the separate GUI frontend, must
  be updated.

### Risks
- **TCK regression**: TCK seed datasets used an EXTERNAL artifact to stay visible in the catalog without
  an S3 object. Mitigation: the TCK seeds use FILE artifacts, and both TCK environments upload the
  matching S3 objects before the TCK runs (#525).
- **Divergence with in-flight branches**: an unmerged branch (`feature/dcp-keycloak`, ADR D-ARC-008 on
  that branch) lists `/artifacts/*` as a public endpoint. Mitigation: whichever change reaches `develop`
  second removes the route from that allow-list and amends D-ARC-008.

## Related
- Decisions: [D-ARC-005](D-ARC-005-internal-call-zone-with-in-memory-key.md), [D-TEC-008](../technical/D-TEC-008-rustfs-s3-storage-backend.md)
- Docs: [Data transfer](../../../data-transfer/doc/data-transfer.md), [S3 configuration](../../s3_configuration.md), [Architecture](../../architecture.md)
- Tickets: #523, #524, #525, #526, #527
