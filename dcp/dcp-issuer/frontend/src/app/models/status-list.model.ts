export interface StatusListSummary {
  id: string;
  url: string;
  issuerDid: string;
  statusPurpose: string;
  profile: string | null;
  size: number;
  allocatedCount: number;
  revokedCount: number;
  createdAt: string | null;
}

export interface StatusListDetail extends StatusListSummary {
  revokedIndices: number[];
}
