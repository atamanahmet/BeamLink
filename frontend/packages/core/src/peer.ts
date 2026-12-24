export type PeerSummary = {
  id: string;
  deviceName: string;
  ipAddress: string;
  online: boolean;
  tlsPort?: number | null;
  tlsFingerprint?: string | null;
};
