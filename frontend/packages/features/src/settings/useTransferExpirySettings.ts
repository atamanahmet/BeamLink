import { useEffect, useState } from "react";
import type { TransferExpiry, TransferExpiryApi } from "@beamlink/core";
import {
  loadTransferExpiryAction,
  saveTransferExpiryAction,
} from "./transferExpiryActions.ts";
import type { TransferExpiryState } from "./types.ts";

/**
 * Loads and saves the idle expiry hours.
 */
export function useTransferExpirySettings(api: TransferExpiryApi) {
  const [state, setState] = useState<TransferExpiryState>({
    value: null,
    save: "idle",
    error: null,
  });

  useEffect(() => {
    void loadTransferExpiryAction(api, setState);
  }, [api]);

  return {
    state,
    onChange: (patch: Partial<TransferExpiry>) =>
      setState((prev) =>
        prev.value
          ? { ...prev, value: { ...prev.value, ...patch }, error: null }
          : prev,
      ),
    onSave: () => void saveTransferExpiryAction(api, state, setState),
  };
}
