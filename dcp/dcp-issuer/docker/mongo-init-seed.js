// Seeds sample DCP credential requests into issuer_db on first MongoDB startup.
// Executed automatically by the mongo Docker image from /docker-entrypoint-initdb.d/.
const issuerDb = db.getSiblingDB('issuer_db');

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
      createdAt: new Date()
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
      createdAt: new Date()
    }
  },
  { upsert: true }
);
