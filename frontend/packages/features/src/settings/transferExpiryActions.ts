import { problemFromUnknown, type TransferExpiryApi } from "@beamlink/core";
import type { TransferExpiryState } from "./types.ts";

type SetTransferExpiry = (
  updater: (prev: TransferExpiryState) => TransferExpiryState,
) => void;

/**
 * Reads the stored expiry hours. The value stays null when the read fails.
 */
export async function loadTransferExpiryAction(
  api: TransferExpiryApi,
  setState: SetTransferExpiry,
): Promise<void> {
  try {
    const value = await api.getTransferExpiry();
    setState((prev) => ({ ...prev, value, error: null, correlationId: null }));
  } catch (err: unknown) {
    const problem = problemFromUnknown(err);
    setState((prev) => ({
      ...prev,
      error: problem.detail ?? "Failed to load expiry settings.",
      correlationId: problem.correlationId,
    }));
  }
}

/**
 * Saves the expiry hours. Does nothing before they are loaded.
 */
export async function saveTransferExpiryAction(
  api: TransferExpiryApi,
  state: TransferExpiryState,
  setState: SetTransferExpiry,
): Promise<void> {
  if (!state.value) return;
  setState((prev) => ({ ...prev, save: "saving", error: null, correlationId: null }));
  try {
    await api.putTransferExpiry(state.value);
    setState((prev) => ({ ...prev, save: "success" }));
    setTimeout(() => setState((prev) => ({ ...prev, save: "idle" })), 2500);
  } catch (err: unknown) {
    const problem = problemFromUnknown(err);
    setState((prev) => ({
      ...prev,
      save: "error",
      error: problem.detail ?? "Failed to save expiry settings.",
      correlationId: problem.correlationId,
    }));
  }
}
