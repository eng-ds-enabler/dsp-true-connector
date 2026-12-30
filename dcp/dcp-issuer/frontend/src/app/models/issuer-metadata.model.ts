export interface CredentialObject {
  id: string;
  credentialType: string;
  profile: string;
  offerReason?: string;
  bindingMethods?: string[];
}

export interface IssuerMetadata {
  issuer: string;
  credentialsSupported: CredentialObject[];
}

export interface HealthResponse {
  status: string;
}
