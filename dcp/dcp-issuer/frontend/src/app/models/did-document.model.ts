export interface VerificationMethod {
  id: string;
  type: string;
  controller: string;
  publicKeyJwk?: Record<string, unknown>;
}

export interface DidServiceEntry {
  id: string;
  type: string;
  serviceEndpoint: string | Record<string, unknown>;
}

export interface DidDocument {
  '@context'?: string[];
  id: string;
  verificationMethod?: VerificationMethod[];
  authentication?: string[];
  assertionMethod?: string[];
  service?: DidServiceEntry[];
  [key: string]: unknown;
}
