# DCP Issuer UI — Architecture, Docker Build, and IDE Development Guide

This guide explains how the Angular 19 frontend (`dcp/dcp-issuer/frontend`) and Spring Boot backend (`dcp/dcp-issuer`) are packaged and served together, how the single Docker image is built, and how to run both from IntelliJ IDEA or any other IDE.

---

## 1. How Spring Boot and Angular Are Served Together

Both backend and frontend run inside a **single Spring Boot process on port `8084`** (no separate Nginx or reverse proxy required):

```
Browser (http://localhost:8084)
  ├── GET /              ──► IssuerUiController redirects to /ui/
  ├── GET /ui/**         ──► Static Angular assets (JS/CSS/index.html) from /home/nobody/static/ui/
  │                          SPA routes without extensions (e.g. /ui/login, /ui/home) forward to /ui/index.html
  ├── /api/issuer/**     ──► Administration REST API (HTTP Basic, authority DCP_ISSUER_ADMIN)
  │     └── GET /api/issuer/auth/me  ──► Validates credentials & returns { username, authorities }
  ├── /issuer/**         ──► DCP protocol endpoints (Self-Issued ID Token Bearer auth)
  ├── /.well-known/**    ──► Public DID documents
  └── /actuator/health   ──► Public health endpoint
```

### Key Configuration & Security Details

- **Angular base href**: Built with `baseHref: "/ui/"` (`angular.json`), so all assets and client routes live under `/ui/`.
- **Spring static locations** (`application.properties`):
  ```properties
  dcp.security.ui.enabled=true
  spring.web.resources.static-locations=file:/home/nobody/static/,classpath:/static/
  ```
- **Fail-closed security preserved**: `DcpDefaultSecurityConfiguration` permits anonymous `GET` and `HEAD` requests only on `/`, `/ui`, and `/ui/**` when `dcp.security.ui.enabled=true`. Every other unmapped path (for example `/some/other/path`) continues returning `403 Forbidden`.
- **SPA route forwarding**: `IssuerUiController` (active only when `dcp.security.ui.enabled=true`) redirects `/` and `/ui` to `/ui/`, and forwards extensionless routes under `/ui/**` (such as `/ui/login` and `/ui/home`) to `/ui/index.html` so browser refreshes work.
- **Browser login without native Basic Auth popup**: Angular sends `X-Requested-With: XMLHttpRequest` on `/api/issuer/**` requests. When that header is present, `DcpDefaultSecurityConfiguration` omits `WWW-Authenticate: Basic` on `401` responses so the login form displays its error banner instead of triggering the browser's native auth dialog. Non-XHR API clients (e.g. `curl`) still receive `WWW-Authenticate: Basic`.

---

## 2. How the Single Docker Image Is Built

`dcp/dcp-issuer/Dockerfile` is a **two-stage Docker build**:

1. **Stage 1 (`frontend-builder`, `node:22-alpine`)**:
   - Copies `frontend/package.json` and `frontend/package-lock.json` and runs `npm ci`.
   - Copies `frontend/` and runs `npm run build`, outputting the production Angular bundle to `/frontend/dist/dcp-issuer-ui/browser`.
   - `.dockerignore` excludes `frontend/node_modules`, `frontend/dist`, `.angular`, and Playwright report folders from the Docker build context.
2. **Stage 2 (`eclipse-temurin:21-jre-alpine`)**:
   - Copies `target/dcp-issuer-exec.jar` to `/home/nobody/dcp-issuer.jar`.
   - Copies the compiled Angular output from Stage 1 into `/home/nobody/static/ui`.
   - Runs as non-root user `65534` and exposes port `8084`.

### Build Commands

First build the Spring Boot executable JAR with Maven (from the repository root), then build the Docker image:

```bash
# 1. Build dcp-issuer-exec.jar (from repo root)
mvn -B package -DskipTests -pl dcp/dcp-issuer -am

# 2. Build the single Docker image containing both backend and Angular UI
docker build -t dcp-issuer:local -f dcp/dcp-issuer/Dockerfile dcp/dcp-issuer
```

### Run the Docker Image Locally

> **Note**: `dcp-issuer-exec.jar` excludes `*.properties` and `*.p12` files by design (`pom.xml`), so mount your config/certificates directory at runtime and configure at least one admin user (`dcp.admin.users[0].*`).

```bash
docker network create dcp-issuer-net

# Start MongoDB
docker run -d --name dcp-issuer-mongo --network dcp-issuer-net mongo:7

# Start dcp-issuer (backend + UI on http://localhost:8084)
docker run -d --name dcp-issuer --network dcp-issuer-net -p 8084:8084 \
  -v "$(pwd)/dcp/dcp-issuer/src/main/resources:/config:ro" \
  -v dcp-issuer-signing:/home/nobody/data/dcp \
  -e SPRING_CONFIG_ADDITIONAL_LOCATION=file:/config/ \
  -e DCP_KEYSTORE_PATH=/home/nobody/data/dcp/issuer-signing.p12 \
  -e SPRING_SSL_BUNDLE_JKS_CONNECTOR_KEYSTORE_LOCATION=file:/config/dcp-issuer.p12 \
  -e SPRING_SSL_BUNDLE_JKS_CONNECTOR_TRUSTSTORE_LOCATION=file:/config/dsp-truststore.p12 \
  -e SPRING_DATA_MONGODB_HOST=dcp-issuer-mongo \
  -e DCP_SECURITY_UI_ENABLED=true \
  -e DCP_ADMIN_USERS_0_USERNAME=issuer-admin \
  -e DCP_ADMIN_USERS_0_PASSWORD='{noop}admin-password' \
  -e DCP_ADMIN_USERS_0_AUTHORITIES_0=DCP_ISSUER_ADMIN \
  dcp-issuer:local
```

Open **http://localhost:8084** (redirects to `http://localhost:8084/ui/login`) and sign in with `issuer-admin` / `admin-password`.

---

## 3. Running Backend and Frontend from IntelliJ IDEA (or Any IDE)

For day-to-day development, run **MongoDB**, the **Spring Boot backend** (`8084`), and the **Angular dev server** (`4200` with API proxy) side by side. This gives you Java debugging and instant Angular live reload.

### Prerequisites

- JDK 21 & Maven 3.9+
- Node.js 22+ & npm
- Docker (for MongoDB) or a local MongoDB on `localhost:27017`

### Step 1: Start MongoDB

```bash
docker run -d --name issuer-mongo -p 27017:27017 mongo:7
```

### Step 2: Run the Backend (`IssuerApplication`) in Your IDE

`dcp-issuer` fails closed when no admin user is configured, so pass a development admin user when starting the application.

#### IntelliJ IDEA
1. Open the repository root as a Maven project.
2. Locate `dcp/dcp-issuer/src/main/java/it/eng/dcp/issuer/IssuerApplication.java`.
3. Create or edit a **Spring Boot** / **Application** Run Configuration for `it.eng.dcp.issuer.IssuerApplication`:
   - **Use classpath of module**: `dcp-issuer`
   - **Program arguments** (or **Environment variables**):
     ```text
     --dcp.admin.users[0].username=issuer-admin
     --dcp.admin.users[0].password={noop}admin-password
     --dcp.admin.users[0].authorities[0]=DCP_ISSUER_ADMIN
     ```
     *(Alternatively, as Environment Variables: `DCP_ADMIN_USERS_0_USERNAME=issuer-admin;DCP_ADMIN_USERS_0_PASSWORD={noop}admin-password;DCP_ADMIN_USERS_0_AUTHORITIES_0=DCP_ISSUER_ADMIN`)*
4. Click **Run** or **Debug**. The backend starts on `http://localhost:8084`.

#### VS Code / Eclipse / CLI
Run the same arguments via your IDE's Java launch configuration or from the terminal:

```bash
mvn -pl dcp/dcp-issuer spring-boot:run \
  -Dspring-boot.run.arguments="--dcp.admin.users[0].username=issuer-admin --dcp.admin.users[0].password={noop}admin-password --dcp.admin.users[0].authorities[0]=DCP_ISSUER_ADMIN"
```

### Step 3: Run the Angular Frontend Dev Server

#### IntelliJ IDEA
1. Open `dcp/dcp-issuer/frontend/package.json`.
2. Install dependencies once (`npm install` via terminal or IDEA's npm tool window).
3. Click the green Run icon next to the `"start"` script (`ng serve --proxy-config proxy.conf.json`) — or create an **npm** Run Configuration with:
   - **package.json**: `dcp/dcp-issuer/frontend/package.json`
   - **Command**: `run`
   - **Scripts**: `start`

#### VS Code / Any IDE Terminal
```bash
cd dcp/dcp-issuer/frontend
npm install
npm start
```

- Angular dev server runs at **http://localhost:4200/ui/login** with live reload.
- `proxy.conf.json` automatically proxies all `/api/**` calls to `http://localhost:8084` (no CORS setup needed).

### Optional: Serve the Production Angular Build Directly from Spring Boot in IDE

If you want to test the single-port Spring Boot static serving locally without Docker:

1. Build Angular:
   ```bash
   cd dcp/dcp-issuer/frontend
   npm run build
   mkdir -p /tmp/dcp-issuer-static/ui
   cp -r dist/dcp-issuer-ui/browser/* /tmp/dcp-issuer-static/ui/
   ```
2. Add this program argument to your `IssuerApplication` IDE run configuration:
   ```text
   --spring.web.resources.static-locations=file:/tmp/dcp-issuer-static/,classpath:/static/
   ```
3. Open **http://localhost:8084**.

---

## 4. Running Playwright E2E Tests

With `dcp-issuer` running on `http://localhost:8084` (serving the built UI) or `ng serve` on `http://localhost:4200`:

```bash
cd dcp/dcp-issuer/frontend

# Install Chromium once
npx playwright install chromium

# Run against Spring Boot serving the built UI (default: http://localhost:8084)
ISSUER_ADMIN_USERNAME=issuer-admin \
ISSUER_ADMIN_PASSWORD=admin-password \
npm run test:e2e

# Or run against the Angular dev server
PLAYWRIGHT_BASE_URL=http://localhost:4200 \
ISSUER_ADMIN_USERNAME=issuer-admin \
ISSUER_ADMIN_PASSWORD=admin-password \
npm run test:e2e
```

In GitHub Actions, `.github/workflows/dcp-issuer-ui.yml` automatically builds both the JAR and Angular UI, starts MongoDB + `dcp-issuer`, and runs `npm run test:e2e` on changes under `dcp/dcp-issuer/**` or `dcp/dcp-common/**`.

---

## 5. OpenAPI / Swagger UI

OpenAPI documentation is property-gated and **disabled by default** in `application.properties` (`springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`), and enabled in `docker-compose.yml` for local development.

When enabled:
- **Swagger UI**: `http://localhost:8084/swagger-ui/index.html`
- **Issuer Administration API spec**: `http://localhost:8084/v3/api-docs/issuer-admin-api` (`basicAuth`, `/api/issuer/**`)
- **DCP Protocol spec**: `http://localhost:8084/v3/api-docs/dcp-protocol` (`bearerAuth` on protocol routes, public on DID & status lists)

Operation and schema descriptions live in `dcp/dcp-issuer/src/main/resources/openapi/dcp-issuer-docs.yaml` and are verified by `IssuerOpenApiDocsDriftIT`.

---

## 6. Available UI Pages

| Route | Purpose |
|---|---|
| `/ui/login` | Administrator sign-in via HTTP Basic (`GET /api/issuer/auth/me`) |
| `/ui/home` | Issuer Dashboard: request counts, revoked credentials, active key, service health, and supported credentials (`GET /api/issuer/metadata`) |
| `/ui/requests` | Credential Requests list with status filtering (`GET /api/issuer/requests`) |
| `/ui/requests/:requestId` | Credential Request details, Approve (optional `customClaims`), and Reject (mandatory reason) |
| `/ui/credentials` | Verifiable Credential Definitions CRUD, lifecycle (`DRAFT`/`ACTIVE`/`REVOKED`), hybrid claim rules, and cascade revocation (`/api/issuer/credentials/**`) |
| `/ui/did-document` | Issuer DID Document viewer (`GET /.well-known/did.json`) with verification methods, services, and raw JSON copy |
| `/ui/keys` | Signing Key Management (`GET /api/issuer/key`) and manual key rotation (`POST /api/issuer/key/rotate`) |
| `/ui/status-lists` | Status Lists overview (`GET /api/issuer/status-lists`) |
| `/ui/status-lists/:listId` | Status List details and irreversible credential entry revocation |
| `/ui/audit` | Audit Trail with event type filtering (`GET /api/issuer/audit`) |

---

## 7. Seeding & Requesting Sample Credentials

### Automatic Seeding in Docker Compose

`dcp/dcp-issuer/docker-compose.yml` mounts `dcp/dcp-issuer/docker/mongo-init-seed.js` into `/docker-entrypoint-initdb.d/`, which automatically inserts two sample credential requests (`req-demo-001` as `RECEIVED` and `req-demo-002` as `REJECTED`) when MongoDB initializes a fresh volume.

To reset and re-seed from scratch:

```bash
cd dcp/dcp-issuer
docker compose down -v
docker compose up -d
```

### Manual Seeding via `mongosh`

If MongoDB already has an existing volume, you can insert an active `CityCredential` definition (with hybrid claim rule `city` restricted to `NoviSad`, `Belgrade`, `Negotin`, `Mojmilovo`) and a sample `RECEIVED` credential request (`req-demo-003`) requesting it:

```bash
docker exec -i dcp-issuer-mongodb mongosh issuer_db --eval '
db.credential_definitions.updateOne(
  { _id: "urn:uuid:c1710000-0000-4000-8000-000000000001" },
  {
    $setOnInsert: {
      _id: "urn:uuid:c1710000-0000-4000-8000-000000000001",
      participantContextId: "Engineering-Issuer",
      credentialType: "CityCredential",
      credentialSchema: "https://example.com/schemas/city-credential.json",
      offerReason: "issuance",
      bindingMethods: ["did:web"],
      profile: "vc20-bssl/jwt",
      defaultClaims: {},
      claimRules: [
        {
          name: "city",
          required: true,
          overridable: true,
          allowedValues: ["NoviSad", "Belgrade", "Negotin", "Mojmilovo"],
          pattern: null
        }
      ],
      status: "ACTIVE",
      createdAt: new Date(),
      updatedAt: new Date(),
      activatedAt: new Date()
    }
  },
  { upsert: true }
);

db.credential_requests.updateOne(
  { _id: "req-demo-003" },
  {
    $setOnInsert: {
      _id: "req-demo-003",
      participantContextId: "Engineering-Issuer",
      issuerPid: "req-demo-003",
      holderPid: "holder-pid-003",
      holderDid: "did:web:localhost%3A8080:connector-a",
      credentialIds: [
        "urn:uuid:c1710000-0000-4000-8000-000000000001"
      ],
      status: "RECEIVED",
      createdAt: new Date()
    }
  },
  { upsert: true }
);
'
```

Verify via admin API:

```bash
curl -s -u issuer-admin:admin http://localhost:8084/api/issuer/requests
```

### Protocol `curl` Request (With a Holder Self-Issued ID Token)

`POST /issuer/credentials` validates a signed Self-Issued ID Token against the Holder's resolvable `did:web` document:

```bash
curl -i -X POST http://localhost:8084/issuer/credentials \
  -H "Authorization: Bearer <SELF_ISSUED_ID_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{
    "@context": ["https://w3id.org/dspace-dcp/v1.0/dcp.jsonld"],
    "type": "CredentialRequestMessage",
    "holderPid": "holder-pid-001",
    "credentials": [
      { "id": "urn:uuid:550e8400-e29b-41d4-a716-446655440000" },
      { "id": "urn:uuid:7c9e6679-7425-40de-944b-e07fc1f90ae7" }
    ]
  }'
```
