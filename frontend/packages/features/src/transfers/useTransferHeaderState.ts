import { useEffect, useState } from "react";
import type { SettingsApi } from "@beamlink/core";
import type { SpeedUnit } from "./speedUnits.ts";
import { fromMbps, parseSpeedInput } from "./speedUnits.ts";
import type { TransferStateFilter } from "./transferFilter.ts";
import { showTransferActionError } from "./showTransferActionError.ts";

/**
 * Total limit draft and filter chip state for the transfers top bar.
 */
export function useTransferHeaderState(
  settingsApi: SettingsApi,
  enabled: boolean,
  unit: SpeedUnit,
) {
  const [filter, setFilter] = useState<TransferStateFilter>("ALL");
  const [totalLimitMbps, setTotalLimitMbps] = useState<number | null>(null);
  const [totalLimitDraft, setTotalLimitDraft] = useState<string | number | null>(null);

  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    void settingsApi
      .getTotalSpeedLimit()
      .then((data) => {
        if (cancelled) return;
        setTotalLimitMbps(data.value);
        setTotalLimitDraft(
          data.value == null ? "" : fromMbps(data.value, unit),
        );
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          showTransferActionError(err, "Could not load the total speed limit.");
        }
      });
    return () => {
      cancelled = true;
    };
  }, [enabled, settingsApi, unit]);

  /**
   * Saves the total speed limit; empty draft means unlimited.
   */
  const saveTotalLimit = async () => {
    if (totalLimitDraft === null) return;
    const raw = totalLimitDraft === "" ? "" : String(totalLimitDraft);
    const parsed = parseSpeedInput(raw, unit);
    if (parsed !== null && Number.isNaN(parsed)) {
      return;
    }
    try {
      await settingsApi.putTotalSpeedLimit(parsed);
      setTotalLimitMbps(parsed);
    } catch (err: unknown) {
      showTransferActionError(err, "Could not save the total speed limit.");
    }
  };

  return {
    filter,
    setFilter,
    totalLimitMbps,
    totalLimitDraft,
    setTotalLimitDraft,
    saveTotalLimit,
  };
}
