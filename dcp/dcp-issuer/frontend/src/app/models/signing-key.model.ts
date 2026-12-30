export interface SigningKey {
  id: string;
  alias: string;
  active: boolean;
  archived: boolean;
  createdAt: string | null;
  archivedAt: string | null;
}
