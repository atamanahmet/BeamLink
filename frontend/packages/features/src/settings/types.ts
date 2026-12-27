import type { TransferExpiry } from "@beamlink/core";

export type SaveState = "idle" | "saving" | "success" | "error";

export interface UploadDirState {
  current: string;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}

export interface LogState {
  opening: boolean;
  error: string | null;
  correlationId?: string | null;
}

export interface CredentialsState {
  currentPassword: string;
  newUsername: string;
  newPassword: string;
  confirmNewPassword: string;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}

export interface SpeedCapState {
  value: string | null;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}

export interface ResumePolicyState {
  value: "OWNER_ONLY" | "ANYONE" | null;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}

export interface MinFreeSpaceState {
  value: string | null;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}

export interface TransferExpiryState {
  value: TransferExpiry | null;
  save: SaveState;
  error: string | null;
  correlationId?: string | null;
}
