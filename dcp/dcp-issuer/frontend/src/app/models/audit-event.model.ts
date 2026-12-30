export interface AuditEvent {
  id: string;
  eventType: string;
  timestamp: string | null;
  description: string | null;
  source: string | null;
  holderDid: string | null;
  issuerDid: string | null;
  credentialTypes: string[];
  requestId: string | null;
  details: Record<string, unknown>;
}
