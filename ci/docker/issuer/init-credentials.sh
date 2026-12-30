#!/usr/bin/env bash
set -euo pipefail

# Idempotent helper to bootstrap a sample hybrid MembershipCredential definition
# against a running DCP Issuer via its Admin REST API.
#
# Environment variables:
#   ISSUER_BASE_URL        (default: http://localhost:8084)
#   ISSUER_ADMIN_USERNAME  (default: issuer-admin)
#   ISSUER_ADMIN_PASSWORD  (required)

ISSUER_BASE_URL="${ISSUER_BASE_URL:-http://localhost:8084}"
ISSUER_ADMIN_USERNAME="${ISSUER_ADMIN_USERNAME:-issuer-admin}"
ISSUER_ADMIN_PASSWORD="${ISSUER_ADMIN_PASSWORD:?ISSUER_ADMIN_PASSWORD must be set}"

SAMPLE_ID="urn:uuid:550e8400-e29b-41d4-a716-446655440000"
API_URL="${ISSUER_BASE_URL%/}/api/issuer/credentials"

echo "Checking existing credential definitions at ${API_URL}..."
EXISTING="$(curl -fsS -u "${ISSUER_ADMIN_USERNAME}:${ISSUER_ADMIN_PASSWORD}" "${API_URL}")"

if echo "${EXISTING}" | grep -q "\"id\":\"${SAMPLE_ID}\""; then
  echo "Credential definition ${SAMPLE_ID} already exists; skipping creation."
  exit 0
fi

echo "Creating DRAFT MembershipCredential (${SAMPLE_ID})..."
curl -fsS -X POST -u "${ISSUER_ADMIN_USERNAME}:${ISSUER_ADMIN_PASSWORD}" \
  -H "Content-Type: application/json" \
  -d "{
    \"id\": \"${SAMPLE_ID}\",
    \"credentialType\": \"MembershipCredential\",
    \"credentialSchema\": \"https://example.com/schemas/membership-credential.json\",
    \"offerReason\": \"issuance\",
    \"bindingMethods\": [\"did:web\"],
    \"profile\": \"vc20-bssl/jwt\",
    \"defaultClaims\": {
      \"membership\": \"EXTERNAL\",
      \"status\": \"Active\"
    },
    \"claimRules\": [
      {
        \"name\": \"membership\",
        \"required\": true,
        \"overridable\": true,
        \"allowedValues\": [\"INTERNAL\", \"EXTERNAL\", \"OWNER\"],
        \"pattern\": null
      },
      {
        \"name\": \"status\",
        \"required\": false,
        \"overridable\": true,
        \"allowedValues\": [\"Active\", \"Suspended\"],
        \"pattern\": null
      }
    ]
  }" \
  "${API_URL}" > /dev/null

echo "Activating MembershipCredential (${SAMPLE_ID})..."
ENCODED_ID="$(printf '%s' "${SAMPLE_ID}" | sed 's/:/%3A/g')"
curl -fsS -X POST -u "${ISSUER_ADMIN_USERNAME}:${ISSUER_ADMIN_PASSWORD}" \
  "${API_URL}/${ENCODED_ID}/activate" > /dev/null

echo "Sample MembershipCredential (${SAMPLE_ID}) created and activated."
