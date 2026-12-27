# D-TEC-011 — Counter-offer `ContractRequestMessage` compliance and provider-initiated negotiation callback routing

## Metadata
- Status: Accepted
- Date: 2026-12-22
- Owner: TRUE Connector team
- Reviewers: —
- Confidence: High
- Supersedes: —
- Superseded by: —
- Tags: dsp, negotiation, counter-offer, callback-address, provider-initiated, tck, workaround
- Risk Level: Low

## Context
Three constraints collided when fixing DSP 2025-1 TCK compliance (#528):

1. **DSP `2025-1` / `2025-1-err2` `ContractRequestMessage` `oneOf` rule**: Per `contract-request-message-schema.json` (aligned upstream in `eclipse-dataspace-protocol-base/DataspaceProtocol#200` and `eclipse-dataspace-protocol-base/DataspaceProtocol#201`), a `ContractRequestMessage` must carry **exclusively one** of `callbackAddress` (initiating request to `POST /negotiations/request`) or `providerPid` (counter-offer to `POST /negotiations/{providerPid}/request`). Previously, `ContractNegotiationAPIService.sendContractRequestMessageAsCounteroffer` sent both `providerPid` and `callbackAddress`, causing TCK test `CN_C:01-02` to fail with `Invalid message: [$: must be valid to one and only one schema, but 2 are valid with indexes '0, 1']`.
2. **Upstream asymmetry in provider-initiated negotiations (`POST /negotiations/offers`)**: In a provider-initiated negotiation, the provider sends its own `callbackAddress` in the initiating `ContractOfferMessage` (`eclipse-dataspace-protocol-base/DataspaceProtocol#154` and `eclipse-dataspace-protocol-base/DataspaceProtocol#155`), so the consumer knows where to reach the provider. However, **the consumer has no protocol field in DSP `2025-1-err2` to send its own `callbackAddress` back to the provider** (so the provider has no protocol mechanism to learn a separate consumer callback URL for subsequent Provider → Consumer callbacks):
   - the consumer's `201 Created` `ContractNegotiation` ACK has no `callbackAddress` field;
   - `ContractNegotiationEventMessage (ACCEPTED)` has no `callbackAddress` field;
   - a counter-offer `ContractRequestMessage` cannot include `callbackAddress` alongside `providerPid`.

   Upstream `eclipse-dataspace-protocol-base/DataspaceProtocol#33` (*Provider initiated negotiations are not implementable*, open and `on-hold`) notes that provider-initiated negotiations are under-specified and proposes removing them in a future specification revision. The DSP TCK does not test provider-initiated offers, while `POST /negotiations/offers` remains in `2025-1-err2`.
3. **Co-hosted provider and consumer routes in TRUE Connector**: Per [D-ARC-002](../architecture/D-ARC-002-provider-consumer-spring-profiles.md), a single connector instance hosts both provider and consumer controllers under `/{tenantId}`. All other consumer negotiation endpoints live under `/{tenantId}/consumer/negotiations/{consumerPid}` (and `/{offers,agreement,events,termination}`) to avoid colliding with provider endpoints (`GET /{tenantId}/negotiations/{providerPid}` and `POST /{tenantId}/negotiations/{providerPid}/{events,termination}`). Previously, `ContractNegotiationAPIService.sendContractOfferMessage` had `.callbackAddress(forwardTo)` commented out and relied on the non-compliant `callbackAddress` sent back during consumer counter-offers, while `ContractNegotiationConsumerCallbackController.handleContractOfferMessage` was mapped only on `/{tenantId}/negotiations/offers`. Once `callbackAddress` was removed from counter-offer `ContractRequestMessage` and `.callbackAddress(forwardTo)` was restored, the provider-initiated Newman suite (`negotiation-api-with-counteroffer-tests`) failed with `404 NoResourceFoundException` on `/{tenantId}/negotiations/{consumerPid}/offers`.

## Decision
Apply two distinct changes — one permanent DSP compliance fix and one reversible route-alias workaround for provider-initiated negotiations:

1. **Permanent DSP compliance fix**:
   - Omit `callbackAddress` in `ContractNegotiationAPIService.sendContractRequestMessageAsCounteroffer` so counter-offer `ContractRequestMessage` payloads carry `providerPid` without `callbackAddress`.
   - Persist `.callbackAddress(forwardTo)` on the saved `ContractNegotiation` in `ContractNegotiationAPIService.sendContractOfferMessage` so provider-initiated negotiations retain the consumer's callback base URL for all follow-up callbacks (counter-offers, agreements, finalization, and termination).
2. **Reversible provider-initiated callback workaround**:
   - Expose `/{tenantId}/consumer/negotiations/offers` alongside the normative `/{tenantId}/negotiations/offers` on `ContractNegotiationConsumerCallbackController.handleContractOfferMessage`.
   - Set `"Forward-To": "{{CONSUMER_PROTOCOL_ENDPOINT}}/consumer"` in `ci/docker/test-cases/negotiation-api-with-counteroffer-tests/negotiation-api-with-counteroffer-tests.json` so both the initial offer and every subsequent provider → consumer callback share the same `/{tenantId}/consumer` base URL.

## Alternatives Considered
- **Keep sending `callbackAddress` on counter-offer `ContractRequestMessage`** → rejected because it violates DSP `2025-1` / `2025-1-err2` `contract-request-message-schema.json` (`oneOf`), fails DSP TCK `CN_C:01-02`, and still leaves the provider without a callback URL whenever a consumer accepts a provider-initiated offer directly without counter-offering.
- **Remove provider-initiated negotiations (`POST /api/v1/negotiations/offer` and `POST /negotiations/offers`) immediately** → rejected for #528 scope because `negotiation-api-with-counteroffer-tests` and `ContractNegotiationOfferedIT` actively exercise provider-initiated offers, and upstream `eclipse-dataspace-protocol-base/DataspaceProtocol#33` is still `on-hold` with `/negotiations/offers` still present in `2025-1-err2`.
- **Remove the `/consumer` prefix from consumer callback routes** → rejected because TRUE Connector co-hosts provider and consumer controllers under `/{tenantId}` ([D-ARC-002](../architecture/D-ARC-002-provider-consumer-spring-profiles.md)); dropping `/consumer` would cause ambiguous route collisions on `GET /{tenantId}/negotiations/{pid}`, `POST /{tenantId}/negotiations/{pid}/events`, and `POST /{tenantId}/negotiations/{pid}/termination`.
- **Move `handleContractOfferMessage` exclusively to `/consumer/negotiations/offers` (dropping `/negotiations/offers`)** → rejected because DSP `2025-1-err2` binds Contract Offer Endpoint (init) to `POST <base>/negotiations/offers`, and existing tests (`ContractNegotiationOfferedIT`) and external callers target `/{tenantId}/negotiations/offers`.

## Rationale
- Separating the permanent `oneOf` fix from the `/consumer/negotiations/offers` route alias restores 65/65 DSP TCK compliance (including `CN_C:01-02`) without breaking provider-initiated negotiations or existing callers.
- **TCK independence**: the `/consumer/negotiations/offers` route alias is **not** required to pass the DSP TCK — both `mvn -pl connector -Ptck verify` and `tck_compliance.yml` pass 65/65 (100%) without it, because the TCK only tests consumer-initiated negotiations. The alias exists solely to keep the provider-initiated negotiation flow (and `build.yml`'s `negotiation-api-with-counteroffer-tests` Newman job) working under the current co-hosted routing.
- DSP `2025-1-err2` (`common.protocol.md`) explicitly allows exposing distinct `<base>` paths on one host; treating `/{tenantId}/consumer` as the consumer `<base>` places all six consumer negotiation endpoints (`GET /negotiations/{consumerPid}`, `POST /negotiations/offers`, and `POST /negotiations/{consumerPid}/{offers,agreement,events,termination}`) under one consistent base path.
- `ConnectorSecurityConfig` already matches `"/*/consumer/**"` in the protocol security chain, and `OpenApiDocsDriftIT` passes with the dual path mapping without altering OpenAPI operation IDs.
- Behavior is directly verified by `ContractNegotiationAPIServiceTest` (`sendContractRequestMessageAsCounteroffer_success`, `postContractOffer_success`), `ContractNegotiationOfferedIT` (`createNegotiationWithOffer_success`, `createNegotiationWithOffer_consumerCallbackPath_success`), `OpenApiDocsDriftIT`, `mvn -pl connector -Ptck verify` (65/65), `tck_compliance.yml` (65/65), and `negotiation-api-with-counteroffer-tests`.

## Consequences

### Positive
- 100% DSP `2025-1` / `2025-1-err2` compliance on counter-offer `ContractRequestMessage` (`CN_C:01-02` passes in both in-repo and Docker TCK suites).
- Provider-initiated negotiations work end-to-end for both counter-offer flows and direct consumer acceptance (no reliance on a counter-offer to learn the consumer callback URL).
- Backward-compatible with existing callers posting to `/{tenantId}/negotiations/offers`.

### Negative
- `ContractNegotiationConsumerCallbackController.handleContractOfferMessage` maps two URL paths (`/negotiations/offers` and `/consumer/negotiations/offers`).
- A provider initiating an offer against a TRUE Connector consumer must supply `.../{tenantId}/consumer` as `Forward-To`, whereas a single-role external DSP consumer uses its plain `<base>`.

### Risks
- **External provider using `/{tenantId}` as consumer `<base>`**: `POST /{tenantId}/negotiations/offers` returns `201 Created`, but follow-up callbacks sent to `/{tenantId}/negotiations/{consumerPid}/...` will 404 on `/offers` and `/agreement` and collide with `ContractNegotiationProviderController` on `GET /negotiations/{pid}`, `POST /events`, and `POST /termination`. Mitigation: document `/{tenantId}/consumer` as the consumer base URL for provider-initiated offers and monitor upstream `eclipse-dataspace-protocol-base/DataspaceProtocol#33`.
- **Accidental regression of `CN_C:01-02` during future cleanup**: Removing the workaround must not re-add `callbackAddress` to counter-offer `ContractRequestMessage`. Mitigation: the revert guide below separates what must remain from what to revert, and `ContractNegotiationAPIServiceTest` asserts the absence of `callbackAddress`.

## How to Revert the Workaround

### Keep (do NOT revert)
- `negotiation/src/main/java/it/eng/negotiation/service/ContractNegotiationAPIService.java` (`sendContractRequestMessageAsCounteroffer`): keep omitting `callbackAddress` when `providerPid` is set — required by DSP `2025-1` / TCK `CN_C:01-02`.
- `negotiation/src/test/java/it/eng/negotiation/service/ContractNegotiationAPIServiceTest.java`: keep the assertion that counter-offer `ContractRequestMessage` carries `providerPid` and omits `callbackAddress`.
- `ContractNegotiationAPIService.sendContractOfferMessage`: keep `.callbackAddress(forwardTo)` (and its assertion in `ContractNegotiationAPIServiceTest#postContractOffer_success`) for as long as provider-initiated offers are supported.

### Option A — Drop only the `/consumer/negotiations/offers` route alias
Use this if provider and consumer roles are later given separate base URLs/hosts, if a future DSP revision adds a consumer callback handshake to provider-initiated offers, or if the team accepts dropping working provider-initiated flows while keeping 100% DSP TCK compliance (both in-repo and Docker TCK remain 65/65 without this mapping):

1. `negotiation/src/main/java/it/eng/negotiation/rest/protocol/ContractNegotiationConsumerCallbackController.java`: change `@PostMapping({"/negotiations/offers", "/consumer/negotiations/offers"})` back to `@PostMapping("/negotiations/offers")`.
2. `connector/src/test/java/it/eng/connector/integration/negotiation/ContractNegotiationOfferedIT.java`: remove `createNegotiationWithOffer_consumerCallbackPath_success`.
3. `ci/docker/test-cases/negotiation-api-with-counteroffer-tests/negotiation-api-with-counteroffer-tests.json`:
   - if provider/consumer roles have separate routing, change `"Forward-To": "{{CONSUMER_PROTOCOL_ENDPOINT}}/consumer"` back to `"{{CONSUMER_PROTOCOL_ENDPOINT}}"`;
   - otherwise (if keeping co-hosted routing and accepting that provider-initiated follow-up callbacks fail after the initial `201 Created`), convert the Newman collection to start with a consumer-initiated `POST /api/v1/negotiations/request` followed by provider and consumer counter-offers, or `build.yml`'s `negotiation-api-with-counteroffer-tests` job will fail.
4. Mark this ADR `Superseded`, move it to `doc/decisions/deprecated/`, and update `doc/decisions/README.md`.

### Option B — Drop provider-initiated negotiations altogether
Use this if upstream `eclipse-dataspace-protocol-base/DataspaceProtocol#33` removes provider-initiated negotiations in a future DSP version:

1. Remove `handleContractOfferMessage` (`POST /negotiations/offers` and `/consumer/negotiations/offers`) from `ContractNegotiationConsumerCallbackController`, `ContractNegotiationConsumerStrategy`, `ContractNegotiationConsumerService`, and `TCKContractNegotiationConsumerService`, together with `ContractNegotiationAPIService.sendContractOfferMessage`, `ContractNegotiationAPIController` `POST /offer`, `ContractNegotiationCallback.getInitialOfferCallback`, and the matching `negotiation-docs.yaml` operation entries (`ContractNegotiationConsumerCallbackController.handleContractOfferMessage` and `sendContractOfferMessage`).
2. Remove the initial-offer tests in `ContractNegotiationOfferedIT`, `ContractNegotiationConsumerCallbackControllerTest`, `ContractNegotiationAPIControllerTest`, `DSPContractNegotiationConsumerServiceTest`, `ContractNegotiationAPIServiceTest`, and `ContractNegotiationCallbackTest`.
3. Update `ci/docker/test-cases/negotiation-api-with-counteroffer-tests/negotiation-api-with-counteroffer-tests.json` to start with a consumer-initiated `ContractRequestMessage`, followed by provider counter-offer (`ContractOfferMessage`) and consumer counter-offer (`ContractRequestMessage`).
4. Supersede this ADR with a new ADR documenting the removal, move this file to `doc/decisions/deprecated/`, and update `doc/decisions/README.md`.

## Related
- Decisions: [D-ARC-002](../architecture/D-ARC-002-provider-consumer-spring-profiles.md)
- Docs: [doc/tck/tck_compliancy.md](../../tck/tck_compliancy.md), [negotiation/doc/model.md](../../../negotiation/doc/model.md)
- Tickets: #528, PR #532; upstream `eclipse-dataspace-protocol-base/DataspaceProtocol#33`, `eclipse-dataspace-protocol-base/DataspaceProtocol#154`, `eclipse-dataspace-protocol-base/DataspaceProtocol#200`
