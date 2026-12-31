// Seeds sample DCP credential definitions and requests into issuer_db on first MongoDB startup.
// Executed automatically by the mongo Docker image from /docker-entrypoint-initdb.d/.
const issuerDb = db.getSiblingDB('issuer_db');
const now = new Date();

issuerDb.credential_definitions.updateOne(
  { _id: 'urn:uuid:550e8400-e29b-41d4-a716-446655440000' },
  {
    $setOnInsert: {
      _id: 'urn:uuid:550e8400-e29b-41d4-a716-446655440000',
      participantContextId: 'Engineering-Issuer',
      credentialType: 'MembershipCredential',
      credentialSchema: 'https://example.com/schemas/membership-credential.json',
      offerReason: 'issuance',
      bindingMethods: ['did:web'],
      profile: 'vc11-sl2021/jwt',
      defaultClaims: { membership: 'EXTERNAL', status: 'Active' },
      claimRules: [
        {
          name: 'membership',
          required: true,
          overridable: true,
          allowedValues: ['INTERNAL', 'EXTERNAL', 'OWNER'],
          pattern: null
        },
        {
          name: 'status',
          required: false,
          overridable: true,
          allowedValues: ['Active', 'Suspended'],
          pattern: null
        }
      ],
      status: 'ACTIVE',
      createdAt: now,
      updatedAt: now,
      activatedAt: now
    }
  },
  { upsert: true }
);

issuerDb.credential_definitions.updateOne(
  { _id: 'urn:uuid:7c9e6679-7425-40de-944b-e07fc1f90ae7' },
  {
    $setOnInsert: {
      _id: 'urn:uuid:7c9e6679-7425-40de-944b-e07fc1f90ae7',
      participantContextId: 'Engineering-Issuer',
      credentialType: 'OrganizationCredential',
      credentialSchema: 'https://example.com/schemas/organization-credential.json',
      offerReason: 'issuance',
      bindingMethods: ['did:web'],
      profile: 'vc20-bssl/jwt',
      defaultClaims: {
        organizationName: 'Example Organization',
        organizationType: 'Corporation',
        status: 'Verified'
      },
      claimRules: [
        {
          name: 'organizationName',
          required: true,
          overridable: true,
          allowedValues: [],
          pattern: null
        },
        {
          name: 'organizationType',
          required: false,
          overridable: true,
          allowedValues: [],
          pattern: null
        }
      ],
      status: 'ACTIVE',
      createdAt: now,
      updatedAt: now,
      activatedAt: now
    }
  },
  { upsert: true }
);

issuerDb.credential_definitions.updateOne(
  { _id: 'urn:uuid:c1710000-0000-4000-8000-000000000001' },
  {
    $setOnInsert: {
      _id: 'urn:uuid:c1710000-0000-4000-8000-000000000001',
      participantContextId: 'Engineering-Issuer',
      credentialType: 'CityCredential',
      credentialSchema: 'https://example.com/schemas/city-credential.json',
      offerReason: 'issuance',
      bindingMethods: ['did:web'],
      profile: 'vc20-bssl/jwt',
      defaultClaims: {},
      claimRules: [
        {
          name: 'city',
          required: true,
          overridable: true,
          allowedValues: ['NoviSad', 'Belgrade', 'Negotin', 'Mojmilovo'],
          pattern: null
        }
      ],
      status: 'ACTIVE',
      createdAt: now,
      updatedAt: now,
      activatedAt: now
    }
  },
  { upsert: true }
);

issuerDb.credential_requests.updateOne(
  { _id: 'req-demo-001' },
  {
    $setOnInsert: {
      _id: 'req-demo-001',
      participantContextId: 'Engineering-Issuer',
      issuerPid: 'req-demo-001',
      holderPid: 'holder-pid-001',
      holderDid: 'did:web:localhost%3A8080:connector-a',
      credentialIds: [
        'urn:uuid:550e8400-e29b-41d4-a716-446655440000',
        'urn:uuid:7c9e6679-7425-40de-944b-e07fc1f90ae7'
      ],
      status: 'RECEIVED',
      createdAt: now
    }
  },
  { upsert: true }
);

issuerDb.credential_requests.updateOne(
  { _id: 'req-demo-002' },
  {
    $setOnInsert: {
      _id: 'req-demo-002',
      participantContextId: 'Engineering-Issuer',
      issuerPid: 'req-demo-002',
      holderPid: 'holder-pid-002',
      holderDid: 'did:web:localhost%3A8090:connector-b',
      credentialIds: [
        'urn:uuid:550e8400-e29b-41d4-a716-446655440000'
      ],
      status: 'REJECTED',
      rejectionReason: 'Demo rejected request (missing organization attestation)',
      createdAt: now
    }
  },
  { upsert: true }
);

issuerDb.credential_requests.updateOne(
  { _id: 'req-demo-003' },
  {
    $setOnInsert: {
      _id: 'req-demo-003',
      participantContextId: 'Engineering-Issuer',
      issuerPid: 'req-demo-003',
      holderPid: 'holder-pid-003',
      holderDid: 'did:web:localhost%3A8080:connector-a',
      credentialIds: [
        'urn:uuid:c1710000-0000-4000-8000-000000000001'
      ],
      status: 'RECEIVED',
      createdAt: now
    }
  },
  { upsert: true }
);
