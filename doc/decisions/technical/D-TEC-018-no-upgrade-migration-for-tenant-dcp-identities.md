# D-TEC-018 — No upgrade migration for the switch to tenant DCP identities

## Metadata
- Status: Accepted
- Date: 2026-12-16
- Owner: DCP / connector tenancy
- Reviewers: —
- Confidence: High
- Supersedes: —
- Superseded by: —
- Tags: dcp, multi-tenant, migration, compatibility, persistence
- Risk Level: Low

## Context
#448 makes `dcp.participant.resolver=path` the connector default, so every enabled tenant becomes its own DCP
participant with the DID `did:web:<host>:<tenantId>` (D-ARC-007). Two kinds of stored data predate the switch:

- DCP records (holder credentials, credential requests, status records, key metadata, status lists, DCP audit
  events) partitioned under the single `default` participant context of `fixed` mode, which no tenant can
  read in `path` mode;
- tenants whose `Tenant.participantId` is a free-form value instead of their DID. #479 rejects such values for
  new tenants and reports existing ones with a startup warning.

D-ARC-007 and spec #439 planned for #448 to re-key `default` records to a configured tenant and to realign
existing tenants' `participantId`. When #448 was implemented, no connector with DCP was running in production.
The only databases are CI and integration-test databases, which start empty (Testcontainers,
`docker compose … down -v`), and developer databases. The seed loader (`InitialDataLoader`) replaces each
seeded document by `_id` on every start, so seeded tenants pick up the DID `participantId` from the seed files
with no migration. A re-key step would have no data to act on, and it has risks of its own: moving an active
`key_metadata` record into a tenant that already has an active key leaves that tenant with two active keys,
and moved credentials keep the old holder DID, which the Verifier's holder binding (#400) rejects.

## Decision
The switch to tenant DCP identities ships without any data migration. The connector provides neither a
`default`-to-tenant re-key of DCP records nor an automatic realignment of existing `Tenant.participantId`
values. `path` mode is supported only on a database that starts empty or is seeded from the
`initial_data*.json` files. The #479 startup warning remains the only signal for a tenant whose
`participantId` is not its DID.

## Alternatives Considered
- **Re-key `default` records to a tenant named by a property (`dcp.participant.migrate-default-to`)** →
  rejected because no deployment holds `default` records worth keeping, the step can leave a tenant with two
  active signing keys, and the credentials it moves stay bound to the old DID, so they cannot be presented.
- **Realign every enabled tenant's `participantId` to its DID at startup** → rejected because seeded tenants
  are already rewritten by the seed loader, tenants created in `path` mode get the DID from #479, and the step
  would let a startup component bypass the API's immutability of `participantId` with nothing to fix.
- **Keep both steps as an untested safety net** → rejected because code with no data to act on cannot be
  validated against real data, adds a configuration property to the DCP library and implies an upgrade path
  that the project does not support.

## Rationale
With no deployment to upgrade, a migration only adds code, configuration and test burden. Requiring a fresh
or seeded database keeps `path` mode on one data layout and one code path, as D-ARC-007 intends, and avoids
the key and credential-binding failures a re-key would introduce. The #479 warning still makes any leftover
mismatch visible in a developer database.

## Consequences

### Positive
- No re-key code, property or startup step to maintain or test; `dcp-common` keeps its configuration surface.
- No path that could leave a tenant with two active keys or with credentials bound to another DID.
- `Tenant.participantId` stays immutable through every code path.

### Negative
- An existing `fixed`-mode database cannot move to `path` mode in place. Its `default` DCP records stay
  invisible to tenants, and credentials must be issued again to the tenant DIDs.
- A tenant created in `fixed` mode with a free-form `participantId` keeps it in `path` mode, so its DSP
  `assigner`/`assignee` differ from its DID until the tenant is recreated.

### Risks
- A connector reaches production in `fixed` mode before a later switch to `path`. Mitigation: the upgrade
  note in `CHANGELOG.md` and the operator docs state that `path` needs a fresh or seeded database. A migration
  then needs its own decision, alongside the host-change migration of #480.
- A developer database keeps a mismatching tenant. Mitigation: the #479 startup warning names the tenant, its
  current `participantId` and the expected DID; recreate the tenant or reset the database.

## Related
- Decisions: [D-ARC-007](../architecture/D-ARC-007-dcp-participant-context.md),
  [D-TEC-017](../../../dcp/doc/decisions/D-TEC-017-fixed-mode-root-did-compatibility.md)
- Docs: [Connector tenant and DCP participant context](../../../dcp/doc/connector-tenant-participant-context.md),
  [DCP configuration properties](../../../dcp/CONFIGURATION_PROPERTIES.md)
- Tickets: #448, #479, #480, #397, spec #439
