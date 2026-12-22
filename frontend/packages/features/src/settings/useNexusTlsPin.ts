import { useCallback, useEffect, useRef, useState } from "react";
import { CONNECT_FAILED, problemFromUnknown } from "@beamlink/core";
import {
  draftFromStatus,
  parseNexusTlsUrl,
  shouldAutoProbe,
  type NexusTlsPinAdapter,
  type NexusTlsPinStatus,
} from "./nexusTlsPin.ts";

export type NexusTlsPinControls = {
  draft: string;
  setDraft: (value: string) => void;
  status: NexusTlsPinStatus;
  pendingFingerprint: string;
  error: string;
  correlationId: string | null;
  busy: boolean;
  probe: () => Promise<void>;
  confirm: () => Promise<void>;
  cancel: () => Promise<void>;
  rePin: () => Promise<void>;
};

const EMPTY: NexusTlsPinStatus = {
  url: "",
  pinSet: false,
  suggestedUrl: "",
  pendingFingerprint: "",
};

/**
 * First-contact probe and confirm for the nexus TLS pin.
 */
export function useNexusTlsPin(adapter: NexusTlsPinAdapter): NexusTlsPinControls {
  const [draft, setDraft] = useState("");
  const [status, setStatus] = useState<NexusTlsPinStatus>(EMPTY);
  const [pendingFingerprint, setPendingFingerprint] = useState("");
  const [error, setError] = useState("");
  const [correlationId, setCorrelationId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const autoProbedRef = useRef("");

  const applyStatus = useCallback((next: NexusTlsPinStatus) => {
    setStatus(next);
    setDraft((prev) => draftFromStatus(prev, next.url, next.suggestedUrl));
    if (next.pendingFingerprint) {
      setPendingFingerprint(next.pendingFingerprint);
    }
  }, []);

  const refresh = useCallback(async () => {
    applyStatus(await adapter.getStatus());
  }, [adapter, applyStatus]);

  useEffect(() => {
    adapter.getStatus().then(applyStatus).catch(() => {});
  }, [adapter, applyStatus]);

  /**
   * Runs one action with busy and error state. Returns true when it succeeded.
   */
  const guarded = useCallback(
    async (fallback: string, action: () => Promise<void>): Promise<boolean> => {
      setBusy(true);
      setError("");
      setCorrelationId(null);
      try {
        await action();
        return true;
      } catch (err: unknown) {
        const problem = problemFromUnknown(err);
        setError(
          problem.detail ?? (err instanceof Error ? err.message : fallback),
        );
        setCorrelationId(problem.correlationId);
        return false;
      } finally {
        setBusy(false);
      }
    },
    [],
  );

  useEffect(() => {
    if (status.pinSet) return;
    const id = window.setInterval(() => {
      void refresh();
    }, 2000);
    return () => window.clearInterval(id);
  }, [status.pinSet, refresh]);

  const probe = useCallback(async () => {
    const ok = await guarded(CONNECT_FAILED, async () => {
      const { ip, port } = parseNexusTlsUrl(draft || status.suggestedUrl);
      const result = await adapter.probe(ip, port);
      setPendingFingerprint(result.fingerprint);
      setDraft(result.url);
      await refresh();
    });
    if (!ok) autoProbedRef.current = "";
  }, [adapter, draft, status.suggestedUrl, refresh, guarded]);

  useEffect(() => {
    if (busy) return;
    if (!shouldAutoProbe(status.pinSet, status.suggestedUrl, pendingFingerprint)) {
      return;
    }
    if (autoProbedRef.current === status.suggestedUrl) return;
    autoProbedRef.current = status.suggestedUrl;
    void probe();
  }, [busy, status.pinSet, status.suggestedUrl, pendingFingerprint, probe]);

  const confirm = async () => {
    await guarded("Nexus TLS confirm failed", async () => {
      const { ip, port } = parseNexusTlsUrl(draft);
      await adapter.confirm(ip, port, pendingFingerprint);
      setPendingFingerprint("");
      await refresh();
    });
  };

  const cancel = async () => {
    await guarded("Cancel failed", async () => {
      await adapter.cancel();
      setPendingFingerprint("");
      await refresh();
    });
  };

  const rePin = async () => {
    await guarded("Clear pin failed", async () => {
      await adapter.clearPin();
      setPendingFingerprint("");
      autoProbedRef.current = "";
      await refresh();
    });
  };

  return {
    draft,
    setDraft,
    status,
    pendingFingerprint,
    error,
    correlationId,
    busy,
    probe,
    confirm,
    cancel,
    rePin,
  };
}
