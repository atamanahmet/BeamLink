import { useState } from "react";
import { useNavigate } from "react-router";
import { problemFromUnknown } from "@beamlink/core";
import { eraseAll } from "../api/authApi";
import { recoveryErrorMessage } from "../recoveryErrorMessage.ts";
import { useAuthStore } from "../store/authStore";

/**
 * Dialog state of erase all. Closing after success goes to setup.
 */
export function useEraseAll() {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [correlationId, setCorrelationId] = useState<string | null>(null);
  const [result, setResult] = useState<string | null>(null);

  const run = async () => {
    setPending(true);
    setError(null);
    setCorrelationId(null);
    try {
      await eraseAll();
      setResult("All nexus data was erased.");
    } catch (err) {
      setError(recoveryErrorMessage(err));
      setCorrelationId(problemFromUnknown(err).correlationId);
    } finally {
      setPending(false);
    }
  };

  const close = () => {
    if (pending) return;
    const goSetup = result != null;
    setOpen(false);
    setError(null);
    setCorrelationId(null);
    setResult(null);
    if (goSetup) {
      useAuthStore.getState().clearSession();
      useAuthStore.getState().setStatus("setup");
      navigate("/setup", { replace: true });
    }
  };

  return {
    open,
    show: () => setOpen(true),
    pending,
    error,
    correlationId,
    result,
    run,
    close,
  };
}
