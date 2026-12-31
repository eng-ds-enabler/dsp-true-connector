# Connector DCP Holder Management — UI Team Hand-Off Specification

**Target Repository:** `eng-ds-enabler/dsp-true-connector-ui` (Angular 19 + Angular Material)  
**Backend Reference:** `eng-ds-enabler/dsp-true-connector` (API base: `${environment.TC_ROOT_API_URL}/dcp` → `/api/v1/dcp/**`)  
**Companion Analysis:** `dcp/doc/CONNECTOR_DCP_HOLDER_UI_ANALYSIS.md`

---

## 1. Purpose & Scope

This document gives the frontend team everything required to implement the **Verifiable Credentials (DCP Holder)** feature in `dsp-true-connector-ui`:

- Runtime feature detection so the UI shows DCP features **only when DCP is enabled on the connector**
- Tenant-isolated UI for **Tenant Admins (`ROLE_ADMIN`)** in SaaS multi-tenant deployments
- Four functional views inside one tabbed page:
  1. **Request Credentials** — fetch DCP Issuer metadata and request Verifiable Credentials (VCs)
  2. **Credential Requests** — monitor credential request statuses (`PENDING`, `ISSUED` / Approved, `REJECTED` with reason) and refresh status on demand
  3. **Stored Credentials (Read-Only Wallet)** — inspect issued VCs, claims, validity, and issuer-side revocation status
  4. **DID Document & Signing Keys** — inspect/copy/download the tenant's DID document, view active/archived keys, and rotate the signing key

### Explicitly Out of Scope (Do Not Implement)
- **No VC revocation or deletion buttons** in the Connector UI. In Eclipse DCP v1.0, cryptographic revocation is strictly Issuer-owned (Bitstring Status List / StatusList2021). The connector wallet is **read-only**.
- **No Super Admin access** to the DCP page. `ROLE_SUPER_ADMIN` has no tenant DID and is rejected (`403`) by all tenant DCP endpoints.
- **No static frontend feature flag** (`environment.dcpEnabled`) is needed — visibility is driven dynamically by `GET /api/v1/dcp/status`.

---

## 2. Access Control, Multi-Tenancy & Feature Gating

### 2.1 Visibility Matrix

| Backend `dcpEnabled` | Logged-in Role | Sidenav Entry Visible? | `/dcp-credentials` Route Allowed? |
|---|---|---|---|
| `false` | `ROLE_ADMIN` (Tenant Admin) | **No** | **No** → redirect to `/dashboard` |
| `false` | `ROLE_SUPER_ADMIN` | **No** | **No** → redirect to `/dashboard` |
| `true` | `ROLE_SUPER_ADMIN` | **No** | **No** → redirect to `/dashboard` |
| `true` | `ROLE_ADMIN` (Tenant Admin) | **Yes** | **Yes** |

### 2.2 Runtime Feature Detection Flow

1. Immediately after login (or session restoration in `app.component.ts` / `AuthService`), call `GET /api/v1/dcp/status`.
2. Cache the result in `DcpService` (e.g., `BehaviorSubject<DcpCapabilities | null>` or Angular signal).
3. On logout, reset the cached state to `null`.
4. If `GET /api/v1/dcp/status` fails (network error / non-200), fail closed (`dcpEnabled = false`) so the rest of the Connector UI continues working normally.

### 2.3 Authentication & Tenant Isolation

- **Auth headers:** Handled automatically by the existing HTTP auth interceptor (Bearer token / session auth). No custom auth logic needed in `DcpService`.
- **Tenant scoping:** Determined **exclusively on the backend** from the authenticated user's session/JWT (`tenantId`). **Do NOT send `tenantId` or `X-Tenant-Id` headers** from the UI. Every response automatically contains only the logged-in tenant's data.

---

## 3. Backend API Contract

> **Important Serialization Note:**  
> Unlike `catalog`/`negotiation`/`audit` endpoints (which wrap payloads in `GenericApiResponse<T>`), `/api/v1/dcp/**` endpoints are served by the standalone `dcp-holder` module and return **direct JSON payloads** (no `{ response: { data: ... } }` wrapper).

Base URL:
```ts
const baseUrl = environment.DCP_API_URL(); // `${environment.TC_ROOT_API_URL}/dcp`
```

### 3.1 Runtime Capabilities

#### `GET /api/v1/dcp/status`
Always available (even when DCP is disabled). Allowed roles: `ROLE_ADMIN`, `ROLE_SUPER_ADMIN`.

**Response `200 OK` (DCP enabled):**
```json
{
  "dcpEnabled": true,
  "holderEnabled": true,
  "defaultIssuerDid": "did:web:localhost%3A8084:issuer",
  "tenantScopedAccess": true
}
```

**Response `200 OK` (DCP disabled):**
```json
{
  "dcpEnabled": false,
  "holderEnabled": false,
  "defaultIssuerDid": null,
  "tenantScopedAccess": false
}
```

---

### 3.2 Trusted Issuers & Issuer Metadata

#### `GET /api/v1/dcp/trusted-issuers`
Lists trusted issuers the tenant can select from (pre-populates the issuer selector).

**Response `200 OK`:**
```json
[
  {
    "issuerDid": "did:web:localhost%3A8084:issuer",
    "credentialTypes": ["MembershipCredential", "DataProcessorCredential"],
    "isDefault": true
  }
]
```

#### `GET /api/v1/dcp/issuer-metadata`
Fetches DCP `IssuerMetadata` from the default issuer or an optional trusted `issuerDid`.

- **Query param:** `issuerDid` (optional, URL-encoded `did:web:...`). If omitted, backend uses `dcp.issuer.location`.

**Response `200 OK`:**
```json
{
  "issuerDid": "did:web:localhost%3A8084:issuer",
  "issuer": "did:web:localhost%3A8084:issuer",
  "credentialsSupported": [
    {
      "id": "urn:uuid:2c3d4e5f-1111-2222-3333-444455556666",
      "credentialType": "MembershipCredential",
      "profile": "vc20-bssl/jwt",
      "bindingMethods": ["did:web"],
      "credentialSchema": [
        {
          "id": "https://example.org/schemas/membership-credential.json",
          "type": "JsonSchema"
        }
      ],
      "offerReason": "Dataspace participant membership credential",
      "issuancePolicy": {
        "@type": "odrl:Set"
      }
    }
  ]
}
```

**Errors:**
- `400 Bad Request` — malformed `issuerDid`
- `403 Forbidden` — `issuerDid` is not in the trusted issuers allowlist
- `502 Bad Gateway` / `500` — issuer unreachable or metadata resolution failed

---

### 3.3 Credential Requests & Status Tracking

#### `POST /api/v1/dcp/credentials/request`
Requests one or more credentials from the issuer and persists a `PENDING` status record for the tenant.

**Request Body:**
```json
{
  "credentialIds": [
    "urn:uuid:2c3d4e5f-1111-2222-3333-444455556666"
  ],
  "issuerDid": "did:web:localhost%3A8084:issuer"
}
```
*(Note: `issuerDid` is optional; omit or pass `null` to use the default issuer.)*

**Response `201 Created`:**
```json
{
  "id": "67a1b2c3d4e5f60001234567",
  "requestId": "req-8f2a9c10",
  "holderPid": "urn:uuid:9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "issuerPid": null,
  "issuerDid": "did:web:localhost%3A8084:issuer",
  "credentialIds": ["urn:uuid:2c3d4e5f-1111-2222-3333-444455556666"],
  "credentialTypes": ["MembershipCredential"],
  "status": "PENDING",
  "statusDescription": "Awaiting issuer approval",
  "rejectionReason": null,
  "savedCount": 0,
  "createdAt": "2026-04-14T10:15:30Z",
  "updatedAt": "2026-04-14T10:15:30Z"
}
```

#### `GET /api/v1/dcp/requests`
Lists credential requests for the current tenant, sorted newest first.

- **Query param:** `status` (optional): `PENDING` | `RECEIVED` | `ISSUED` | `REJECTED`

**Response `200 OK`:** Array of `CredentialRequestStatusResponse` (same schema as above).

Example **Approved (`ISSUED`)** item:
```json
{
  "id": "67a1b2c3d4e5f60001234567",
  "requestId": "req-8f2a9c10",
  "holderPid": "urn:uuid:9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "issuerPid": "iss-pid-001",
  "issuerDid": "did:web:localhost%3A8084:issuer",
  "credentialIds": ["urn:uuid:2c3d4e5f-1111-2222-3333-444455556666"],
  "credentialTypes": ["MembershipCredential"],
  "status": "ISSUED",
  "statusDescription": "Approved — 1 credential(s) issued and stored",
  "rejectionReason": null,
  "savedCount": 1,
  "createdAt": "2026-04-14T10:15:30Z",
  "updatedAt": "2026-04-14T10:18:02Z"
}
```

Example **Rejected (`REJECTED`)** item:
```json
{
  "id": "67a1b2c3d4e5f60001234568",
  "requestId": "req-4a7e11bc",
  "holderPid": "urn:uuid:3c4d5e6f-1111-2222-3333-444455556666",
  "issuerPid": "iss-pid-002",
  "issuerDid": "did:web:localhost%3A8084:issuer",
  "credentialIds": ["urn:uuid:99999999-1111-2222-3333-444455556666"],
  "credentialTypes": ["DataProcessorCredential"],
  "status": "REJECTED",
  "statusDescription": "Organization does not meet required compliance tier",
  "rejectionReason": "Organization does not meet required compliance tier",
  "savedCount": 0,
  "createdAt": "2026-04-14T10:20:00Z",
  "updatedAt": "2026-04-14T10:22:11Z"
}
```

#### `GET /api/v1/dcp/requests/{id}`
Returns a single `CredentialRequestStatusResponse` for the current tenant. Returns `404 Not Found` if not found or owned by another tenant.

#### `POST /api/v1/dcp/requests/{id}/refresh`
Triggers an on-demand poll of the issuer's status endpoint for a `PENDING` request and returns the updated `CredentialRequestStatusResponse`.

---

### 3.4 Stored Verifiable Credentials (Read-Only Wallet)

#### `GET /api/v1/dcp/credentials`
Lists all stored VCs for the current tenant, sorted by `issuanceDate` descending.

- **Query params (optional):**
  - `credentialType` (string) — filter by credential type
  - `checkRevocation` (boolean, default `true`) — whether to query issuer status list for live revocation status

**Response `200 OK`:**
```json
[
  {
    "id": "urn:uuid:vc-1234-5678",
    "credentialType": "MembershipCredential",
    "profileId": "vc20-bssl/jwt",
    "issuerDid": "did:web:localhost%3A8084:issuer",
    "holderDid": "did:web:connector-a%3A8090:tenants:tenant-a",
    "issuanceDate": "2026-04-14T10:18:00Z",
    "expirationDate": "2027-04-14T10:18:00Z",
    "expired": false,
    "revoked": false,
    "revocationCheckStatus": "VALID"
  }
]
```

`revocationCheckStatus` values:
- `"VALID"` (`revoked: false`) — active and not revoked
- `"REVOKED"` (`revoked: true`) — revoked by the issuer
- `"UNAVAILABLE"` (`revoked: null`) — issuer status list temporarily unreachable (degraded gracefully; UI shows `"Status Unknown"` badge)
- `"NOT_CHECKED"` (`revoked: null`) — credential has no `credentialStatus` or `checkRevocation=false`

#### `GET /api/v1/dcp/credentials/{id}`
Returns full read-only detail of one VC for the current tenant (returns `404` if not found or owned by another tenant).

**Response `200 OK`:**
```json
{
  "id": "urn:uuid:vc-1234-5678",
  "credentialType": "MembershipCredential",
  "profileId": "vc20-bssl/jwt",
  "issuerDid": "did:web:localhost%3A8084:issuer",
  "holderDid": "did:web:connector-a%3A8090:tenants:tenant-a",
  "issuanceDate": "2026-04-14T10:18:00Z",
  "expirationDate": "2027-04-14T10:18:00Z",
  "expired": false,
  "revoked": false,
  "revocationCheckStatus": "VALID",
  "claims": {
    "id": "did:web:connector-a%3A8090:tenants:tenant-a",
    "membershipType": "FullMember",
    "since": "2026-04-14"
  },
  "credentialStatus": {
    "id": "https://issuer.example.org/status/list-1#42",
    "type": "BitstringStatusListEntry",
    "statusPurpose": "revocation"
  }
}
```

---

### 3.5 DID Document & Signing Keys

#### `GET /api/v1/dcp/did`
Returns the current tenant's resolved `DidDocument` JSON.

**Response `200 OK`:**
```json
{
  "@context": [
    "https://www.w3.org/ns/did/v1",
    "https://w3id.org/security/suites/jws-2020/v1"
  ],
  "id": "did:web:connector-a%3A8090:tenants:tenant-a",
  "verificationMethod": [
    {
      "id": "did:web:connector-a%3A8090:tenants:tenant-a#key-20260414",
      "type": "JsonWebKey2020",
      "controller": "did:web:connector-a%3A8090:tenants:tenant-a",
      "publicKeyJwk": { "kty": "RSA", "kid": "key-20260414", "n": "...", "e": "AQAB" }
    }
  ],
  "authentication": ["did:web:connector-a%3A8090:tenants:tenant-a#key-20260414"],
  "assertionMethod": ["did:web:connector-a%3A8090:tenants:tenant-a#key-20260414"],
  "service": [
    {
      "id": "did:web:connector-a%3A8090:tenants:tenant-a#credential-service",
      "type": "CredentialService",
      "serviceEndpoint": "https://connector-a:8090/tenants/tenant-a/dcp"
    }
  ]
}
```

#### `GET /api/v1/dcp/keys`
Lists active and archived signing keys for the current tenant.

**Response `200 OK`:**
```json
[
  {
    "id": "67a1b2c3d4e5f60009999991",
    "alias": "tenant-a-key-20260414-101500",
    "active": true,
    "archived": false,
    "createdAt": "2026-04-14T10:15:00Z",
    "archivedAt": null,
    "withinGracePeriod": true
  },
  {
    "id": "67a1b2c3d4e5f60009999990",
    "alias": "tenant-a-key-20260101-080000",
    "active": false,
    "archived": true,
    "createdAt": "2026-01-01T08:00:00Z",
    "archivedAt": "2026-04-14T10:15:00Z",
    "withinGracePeriod": true
  }
]
```

#### `POST /api/v1/dcp/keys/rotate`
Rotates the current tenant's signing key (creates new active key, archives previous active key, keeps previous public key in DID document during grace period).

**Request Body:** none (`{}` or empty body)

**Response `200 OK`:**
```json
{
  "newAlias": "tenant-a-key-20260414-113000",
  "rotatedAt": "2026-04-14T11:30:00Z",
  "message": "Signing key rotated successfully"
}
```

### 3.6 Standard Error Envelope

All `4xx`/`5xx` errors return JSON:
```json
{
  "error": "UNTRUSTED_ISSUER",
  "message": "Issuer DID is not trusted: did:web:unknown.example.org"
}
```
Display `error.message` (falling back to a generic localized error string) via the existing `SnackbarService` / `ErrorHandlerService`.

---

## 4. UI Layout, Wireframes & Interaction Flows

### 4.1 Sidenav Placement (`app.component.html`)

Add a single entry right below **Audit Trail** (and above the Super Admin-only section):

```html
<div class="configuration" *ngIf="!isSuperAdmin() && isDcpEnabled">
  <a routerLink="/dcp-credentials" routerLinkActive="active" [routerLinkActiveOptions]="{exact: true}">
    <mat-list-item>
      <mat-icon>verified_user</mat-icon>
      <span>Verifiable Credentials</span>
    </mat-list-item>
  </a>
</div>
```

### 4.2 Page Shell (`DcpCredentialsComponent`)

Use a Material page header + `mat-tab-group`:

```text
+------------------------------------------------------------------------------+
|  Verifiable Credentials (DCP)                                                |
|  Manage credential requests, wallet credentials, DID document & signing keys |
+------------------------------------------------------------------------------+
| [ Request Credentials ]  [ Credential Requests (2) ]  [ Stored VCs (3) ]  [ DID & Keys ] |
+------------------------------------------------------------------------------+
|  <Active Tab Content>                                                        |
+------------------------------------------------------------------------------+
```
*(Optional nice-to-have: show a subtle count badge on "Credential Requests" when `PENDING` requests exist.)*

---

### 4.3 Tab 1 — Request Credentials (Issuer Metadata)

```text
+------------------------------------------------------------------------------+
| Issuer: [ did:web:localhost%3A8084:issuer (Default) v ]   [ Fetch Metadata ] |
+------------------------------------------------------------------------------+
| Supported Credentials from Issuer                                            |
| +---+-----------------------+---------------+-----------------+------------+ |
| | [ ] | Credential Type     | Profile       | Binding Methods | Offer Reason| |
| +---+-----------------------+---------------+-----------------+------------+ |
| | [x] | MembershipCredential| vc20-bssl/jwt | did:web         | Dataspace..| |
| | [ ] | DataProcessorCred.. | vc20-bssl/jwt | did:web         | Processor..| |
| +---+-----------------------+---------------+-----------------+------------+ |
|                                                                              |
|  1 credential selected             [ Request Selected Credentials (Primary) ]|
+------------------------------------------------------------------------------+
```

**Behavior & Edge Cases:**
- On tab load, load `GET /api/v1/dcp/trusted-issuers`, pre-select the default issuer, and automatically call `GET /api/v1/dcp/issuer-metadata`.
- Users can pick another trusted issuer from the dropdown (or click **Fetch Metadata** to reload).
- **"Request Selected Credentials"** button is disabled when 0 rows are selected or while a request is in flight.
- On `201 Created`:
  - Show success snackbar: `"Credential request submitted (PENDING issuer approval)"`.
  - Clear selection, reload Tab 2 requests, and automatically switch to **Tab 2 (Credential Requests)**.
- On error (`403` untrusted issuer, `502` issuer unreachable): show an inline Material warning/error banner with a **Retry** button.

---

### 4.4 Tab 2 — Credential Requests (Status Tracking)

```text
+------------------------------------------------------------------------------+
| Filter: (All) (Pending) (Issued / Approved) (Rejected)         [ Refresh ]   |
+------------------------------------------------------------------------------+
| Request ID  | Credentials         | Issuer DID      | Status     | Details   | Actions |
|-------------+---------------------+-----------------+------------+-----------+---------|
| req-8f2a9c  | MembershipCredential| did:web:...8084 | [ISSUED]   | Approved… | [View]  |
| req-4a7e11  | DataProcessorCred   | did:web:...8084 | [REJECTED] | Org does… | [View]  |
| req-9c12ab  | MembershipCredential| did:web:...8084 | [PENDING]  | Awaiting… | [Sync]  |
+------------------------------------------------------------------------------+
```

**Status Badge Color Coding:**
| Backend `status` | UI Label | Badge Color |
|---|---|---|
| `PENDING` | Pending | Amber / Orange |
| `RECEIVED` | Received | Blue |
| `ISSUED` | Approved / Issued | Green |
| `REJECTED` | Rejected | Red |

**Behavior & Edge Cases:**
- **Description / Rejection Reason:** Display `rejectionReason || statusDescription` directly in the table (truncated with tooltip if long) and in full inside the **Request Details** `mat-dialog` (along with `holderPid`, `issuerPid`, `issuerDid`, `credentialIds`, `createdAt`, `updatedAt`).
- **Sync / Refresh Status action:** Shown on `PENDING` rows → calls `POST /api/v1/dcp/requests/{id}/refresh`, updates the row in place, and if status transitioned to `ISSUED`, triggers a background reload of Tab 3 (Stored Credentials) + snackbar notification.
- **Top-right Refresh button:** Reloads `GET /api/v1/dcp/requests` with the active status filter.
- **Empty state:** `"No credential requests yet. Use the 'Request Credentials' tab to request credentials from an issuer."`

---

### 4.5 Tab 3 — Stored Credentials (Read-Only Wallet)

```text
+------------------------------------------------------------------------------+
| Stored Verifiable Credentials (Read-Only)                      [ Refresh ]   |
| Info banner: Credentials are managed by the issuing authority (read-only).   |
+------------------------------------------------------------------------------+
| Type                 | Profile       | Issuer      | Valid Until | Status    | Actions |
|----------------------+---------------+-------------+-------------+-----------+---------|
| MembershipCredential | vc20-bssl/jwt | did:web:... | 2027-04-14  | [Valid]   | [View]  |
| LegacyCredential     | vc11-sl2021   | did:web:... | 2026-06-01  | [Revoked] | [View]  |
+------------------------------------------------------------------------------+
```

**Validity / Revocation Status Derivation (Priority Order):**
1. If `revoked === true` → Red badge **`Revoked by Issuer`**
2. Else if `expired === true` → Grey/Orange badge **`Expired`**
3. Else if `revocationCheckStatus === 'UNAVAILABLE'` → Amber badge **`Status Unknown`** (tooltip: `"Issuer revocation list could not be reached"`)
4. Else → Green badge **`Valid`**

**View Details Dialog (`mat-dialog`):**
- Calls `GET /api/v1/dcp/credentials/{id}`.
- Shows: Credential ID, Type, Profile, Issuer DID, Holder DID, Issued/Expiration dates, Revocation status, and a formatted key-value table or JSON block of `claims` (`credentialSubject`).
- **No delete or revoke buttons.**

---

### 4.6 Tab 4 — DID Document & Signing Keys

```text
+------------------------------------------------------------------------------+
| 1. Tenant DID Document                                                       |
|    DID: did:web:connector-a%3A8090:tenants:tenant-a   [ Copy DID ]           |
|    Service Endpoints: CredentialService -> https://.../tenants/tenant-a/dcp  |
|    [ Copy JSON ]   [ Download did.json ]                                     |
|    +----------------------------------------------------------------------+  |
|    | { "@context": [...], "id": "did:web:...", "verificationMethod": ...} |  |
|    +----------------------------------------------------------------------+  |
+------------------------------------------------------------------------------+
| 2. Signing Keys                                      [ Rotate Signing Key ]  |
| +-------------------------------+----------+------------+------------+-----+ |
| | Key Alias                     | Status   | Created At | Archived At|Grace| |
| +-------------------------------+----------+------------+------------+-----+ |
| | tenant-a-key-20260414-101500  | [Active] | 2026-04-14 | —          | Yes | |
| | tenant-a-key-20260101-080000  | [Archive]| 2026-01-01 | 2026-04-14 | Yes | |
| +-------------------------------+----------+------------+------------+-----+ |
+------------------------------------------------------------------------------+
```

**Key Rotation Confirmation Dialog (`mat-dialog`):**
- Triggered when clicking **Rotate Signing Key**.
- Displays:
  - Current active key alias.
  - Warning text: *"Rotating the signing key immediately activates a new key pair for all outgoing DCP tokens and updates your tenant DID document. The previous public key remains published during the configured grace period to avoid breaking in-flight requests."*
  - Buttons: **Cancel** | **Confirm Rotation** (warn color).
- On confirm:
  - Calls `POST /api/v1/dcp/keys/rotate`.
  - Shows snackbar: `"Signing key rotated. New active alias: <newAlias>"`.
  - Automatically reloads **both** `GET /api/v1/dcp/keys` and `GET /api/v1/dcp/did` so the updated `verificationMethod` is immediately visible.

---

## 5. Frontend Implementation Blueprint (`dsp-true-connector-ui`)

### 5.1 TypeScript Models (`src/app/models/dcp.model.ts`)

```ts
export interface DcpCapabilities {
  dcpEnabled: boolean;
  holderEnabled: boolean;
  defaultIssuerDid: string | null;
  tenantScopedAccess: boolean;
}

export interface TrustedIssuer {
  issuerDid: string;
  credentialTypes: string[];
  isDefault: boolean;
}

export interface CredentialSchemaRef {
  id: string;
  type: string;
}

export interface SupportedCredential {
  id: string;
  credentialType: string;
  profile: string;
  bindingMethods?: string[];
  credentialSchema?: CredentialSchemaRef[];
  offerReason?: string;
  issuancePolicy?: Record<string, unknown>;
}

export interface IssuerMetadata {
  issuerDid?: string;
  issuer: string;
  credentialsSupported: SupportedCredential[];
}

export type CredentialRequestState = 'PENDING' | 'RECEIVED' | 'ISSUED' | 'REJECTED';

export interface CreateCredentialRequestPayload {
  credentialIds: string[];
  issuerDid?: string | null;
}

export interface CredentialRequestStatus {
  id: string;
  requestId: string;
  holderPid: string;
  issuerPid: string | null;
  issuerDid: string | null;
  credentialIds: string[];
  credentialTypes?: string[];
  status: CredentialRequestState;
  statusDescription: string | null;
  rejectionReason: string | null;
  savedCount: number;
  createdAt: string;
  updatedAt: string;
}

export type RevocationCheckStatus = 'VALID' | 'REVOKED' | 'UNAVAILABLE' | 'NOT_CHECKED';

export interface HolderCredential {
  id: string;
  credentialType: string;
  profileId: string;
  issuerDid: string;
  holderDid: string;
  issuanceDate: string;
  expirationDate: string | null;
  expired: boolean;
  revoked: boolean | null;
  revocationCheckStatus: RevocationCheckStatus;
}

export interface HolderCredentialDetail extends HolderCredential {
  claims: Record<string, unknown>;
  credentialStatus?: Record<string, unknown> | null;
}

export interface DidDocument {
  '@context': string[];
  id: string;
  verificationMethod?: Array<Record<string, unknown>>;
  authentication?: unknown[];
  assertionMethod?: unknown[];
  service?: Array<{ id: string; type: string; serviceEndpoint: string }>;
}

export interface SigningKey {
  id: string;
  alias: string;
  active: boolean;
  archived: boolean;
  createdAt: string;
  archivedAt: string | null;
  withinGracePeriod: boolean;
}

export interface KeyRotationResult {
  newAlias: string;
  rotatedAt: string;
  message: string;
}
```

### 5.2 Files to Create / Update

| Action | File Path (`dsp-true-connector-ui`) | Responsibility |
|---|---|---|
| **Modify** | `src/environments/environment*.ts` | Add `DCP_API_URL: () => `${environment.TC_ROOT_API_URL}/dcp`` across all environment files. |
| **Create** | `src/app/models/dcp.model.ts` | Interfaces above. |
| **Create** | `src/app/services/dcp/dcp.service.ts` | HTTP methods for all `/api/v1/dcp/**` endpoints + cached `capabilities$` state + `resetCapabilities()` on logout. |
| **Create** | `src/app/dcp-enabled.guard.ts` | Route guard (mirrors `SuperAdminGuard`): returns `true` only if `!authService.isSuperAdmin && dcpService.isDcpEnabled()`, else redirects to `/dashboard`. |
| **Modify** | `src/app/app.routes.ts` | Add lazy-loaded `/dcp-credentials` route guarded by `[DcpEnabledGuard]`. |
| **Modify** | `src/app/app.component.ts` & `app.component.html` | Load `dcpService.loadCapabilities()` when logged in; expose `isDcpEnabled`; add conditional sidenav link. |
| **Create** | `src/app/components/dcp-credentials/dcp-credentials.component.{ts,html,scss,spec.ts}` | Main 4-tab standalone Material component. |
| **Create** | `src/app/components/dcp-credentials/dialogs/credential-detail-dialog.component.*` | Read-only VC detail modal. |
| **Create** | `src/app/components/dcp-credentials/dialogs/request-detail-dialog.component.*` | Credential request status & rejection reason detail modal. |
| **Create** | `src/app/components/dcp-credentials/dialogs/key-rotation-dialog.component.*` | Confirmation dialog for signing key rotation. |

---

## 6. Acceptance Criteria & QA Checklist

### Automated Unit Tests (`npm test -- --watch=false --browsers=ChromeHeadless`)
- [ ] `DcpService` calls the exact `/api/v1/dcp/**` endpoints without `GenericApiResponse` unwrapping.
- [ ] `DcpService` fails closed (`dcpEnabled = false`) if `GET /api/v1/dcp/status` errors.
- [ ] `DcpEnabledGuard` blocks when `dcpEnabled === false` OR `authService.isSuperAdmin === true`, and allows tenant `ROLE_ADMIN` when `dcpEnabled === true`.
- [ ] Tab 1 disables submit when 0 credentials are selected and submits selected IDs + `issuerDid`.
- [ ] Tab 2 renders distinct badges for `PENDING`, `ISSUED`, `REJECTED` and displays `rejectionReason`.
- [ ] Tab 3 renders read-only VC table with `Valid` / `Expired` / `Revoked by Issuer` / `Status Unknown` badges and contains **zero** revoke/delete buttons.
- [ ] Tab 4 opens confirmation dialog before calling `POST /api/v1/dcp/keys/rotate` and reloads both keys and DID document on success.
- [ ] `npm run build` succeeds with zero TypeScript/lint errors.

### Manual End-to-End Scenarios
1. **DCP Disabled (`application.auth.dcp.enabled=false`):** Log in as Tenant Admin → verify no "Verifiable Credentials" menu item; navigating directly to `/dcp-credentials` redirects to `/dashboard`.
2. **Super Admin (`ROLE_SUPER_ADMIN`, DCP enabled):** Verify no "Verifiable Credentials" menu item and `/dcp-credentials` redirects to `/dashboard`.
3. **Tenant A Happy Path (Approve):** Fetch metadata → select `MembershipCredential` → submit → verify `PENDING` appears in Tab 2 → approve in `dcp-issuer` UI → refresh Tab 2 (`ISSUED`) → verify VC appears in Tab 3 with `Valid` badge and claims in detail modal.
4. **Tenant A Rejection Path:** Submit request → reject in `dcp-issuer` UI with a reason → verify Tab 2 shows red `REJECTED` badge and exact rejection description.
5. **Multi-Tenant Isolation:** Log in as Tenant B → verify Tenant A's requests, VCs, DID document, and signing keys are **not visible**.
6. **Key Rotation & DID Refresh:** Rotate key in Tab 4 → confirm dialog → verify new active key alias appears, old key is marked `Archived` (grace period), and DID document JSON reflects the new key.
7. **Revocation Check Degradation:** Stop/disconnect issuer status list temporarily → verify Tab 3 still loads VCs with `Status Unknown` badge instead of crashing.
