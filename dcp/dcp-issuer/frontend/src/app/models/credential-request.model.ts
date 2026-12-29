export type CredentialRequestStatus = 'PENDING' | 'RECEIVED' | 'ISSUED' | 'REJECTED';

export interface CredentialRequest {
  issuerPid: string;
  holderPid: string | null;
  holderDid: string | null;
  credentialIds: string[];
  status: CredentialRequestStatus;
  rejectionReason: string | null;
  createdAt: string | null;
}

export interface ApproveRequestPayload {
  customClaims?: Record<string, unknown>;
  constraints?: Record<string, unknown>[];
}

export interface RejectRequestPayload {
  reason: string;
}

export interface ActionStatusResponse {
  status: string;
}
