export type CredentialDefinitionStatus = 'DRAFT' | 'ACTIVE' | 'REVOKED';

export type DeleteAction = 'HARD_DELETE' | 'CASCADE_REVOKE';

export interface ClaimRule {
  name: string;
  required: boolean;
  overridable: boolean;
  allowedValues: string[];
  pattern?: string | null;
}

export interface CredentialDefinition {
  id: string;
  credentialType: string;
  credentialSchema: string;
  offerReason: string;
  bindingMethods: string[];
  profile: string;
  issuancePolicy?: Record<string, unknown> | null;
  defaultClaims: Record<string, unknown>;
  claimRules: ClaimRule[];
  status: CredentialDefinitionStatus;
  createdAt: string;
  updatedAt: string;
  activatedAt?: string | null;
  revokedAt?: string | null;
  issuedCount: number;
  activeIssuedCount: number;
  revokedIssuedCount: number;
  pendingRequestCount: number;
  editable: boolean;
  nonEditableReason?: string | null;
  deleteAction: DeleteAction;
}

export interface CreateCredentialDefinitionPayload {
  id?: string | null;
  credentialType: string;
  credentialSchema: string;
  offerReason: string;
  bindingMethods: string[];
  profile: string;
  issuancePolicy?: Record<string, unknown> | null;
  defaultClaims: Record<string, unknown>;
  claimRules: ClaimRule[];
}

export interface UpdateCredentialDefinitionPayload {
  credentialType: string;
  credentialSchema: string;
  offerReason: string;
  bindingMethods: string[];
  profile: string;
  issuancePolicy?: Record<string, unknown> | null;
  defaultClaims: Record<string, unknown>;
  claimRules: ClaimRule[];
}

export interface CredentialOptionsResponse {
  profiles: string[];
  defaultProfile: string;
  bindingMethods: string[];
}

export interface IssuedCredentialSummary {
  id: string;
  credentialDefinitionId: string;
  credentialType: string;
  requestId: string;
  holderDid: string;
  profile: string;
  statusListId?: string | null;
  statusListIndex?: number | null;
  issuedClaims: Record<string, unknown>;
  issuedAt: string;
  revoked: boolean;
  revokedAt?: string | null;
}

export interface DeleteCredentialDefinitionResponse {
  action: 'REVOKED';
  revokedCount: number;
}
