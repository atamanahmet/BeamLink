import { useState } from "react";
import { problemFromUnknown, type SettingsApi } from "@beamlink/core";
import type { ConfirmKind } from "./dangerZoneCopy.ts";
import { isResetBusy, resetErrorMessage } from "./resetErrorMessage.ts";

/**
 * Confirm, run and result state of the reset actions.
 */
export function useDangerZoneReset(
  settingsApi: SettingsApi,
  onAfterFactoryReset?: () => void | Promise<void>,
) {
  const [confirmKind, setConfirmKind] = useState<ConfirmKind | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [correlationId, setCorrelationId] = useState<string | null>(null);
  const [result, setResult] = useState<string | null>(null);
  const [forceAllowed, setForceAllowed] = useState(false);
  const [forceChecked, setForceChecked] = useState(false);

  const close = () => {
    if (pending) return;
    const runAfterFactory = confirmKind === "factory" && result != null;
    setConfirmKind(null);
    setError(null);
    setCorrelationId(null);
    setResult(null);
    setForceAllowed(false);
    setForceChecked(false);
    if (runAfterFactory) {
      void onAfterFactoryReset?.();
    }
  };

  const openConfirm = (kind: ConfirmKind) => {
    setError(null);
    setCorrelationId(null);
    setResult(null);
    setForceAllowed(false);
    setForceChecked(false);
    setConfirmKind(kind);
  };

  /**
   * Runs the selected reset. After 409, a checkbox retry uses force=true.
   */
  const run = async () => {
    if (!confirmKind) return;
    setPending(true);
    setError(null);
    setCorrelationId(null);
    const force = forceChecked;
    try {
      if (confirmKind === "reRegister") {
        const response = await settingsApi.reRegister?.(force);
        setResult(
          response?.message ?? "Identity wiped. Device will connect to a nexus again.",
        );
        return;
      }
      if (confirmKind === "network") {
        await settingsApi.resetNetworkData?.(force);
        setResult("Network data reset complete.");
        return;
      }
      await settingsApi.factoryReset?.(force);
      setResult("Factory reset complete.");
    } catch (err: unknown) {
      setError(resetErrorMessage(err));
      setCorrelationId(problemFromUnknown(err).correlationId);
      if (isResetBusy(err)) {
        setForceAllowed(true);
      }
    } finally {
      setPending(false);
    }
  };

  return {
    confirmKind,
    pending,
    error,
    correlationId,
    result,
    forceAllowed,
    forceChecked,
    setForceChecked,
    openConfirm,
    close,
    run,
  };
}
