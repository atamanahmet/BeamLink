import { useEffect, useState } from "react";
import { problemFromUnknown, type ReceiveConfirmationApi } from "@beamlink/core";
import { ReceiveConfirmationSwitch } from "./ReceiveConfirmationSwitch.tsx";

/**
 * Loads the setting and saves it as soon as the switch changes.
 */
export function ReceiveConfirmationSection({
  api,
}: {
  api: ReceiveConfirmationApi;
}) {
  const [required, setRequired] = useState<boolean | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [correlationId, setCorrelationId] = useState<string | null>(null);

  const showError = (err: unknown, fallback: string) => {
    const problem = problemFromUnknown(err);
    setError(problem.detail ?? fallback);
    setCorrelationId(problem.correlationId);
  };

  useEffect(() => {
    let cancelled = false;
    void api
      .getReceiveConfirmation()
      .then((data) => {
        if (!cancelled) setRequired(data.required);
      })
      .catch((err) => {
        if (!cancelled) showError(err, "Could not load this setting.");
      });
    return () => {
      cancelled = true;
    };
  }, [api]);

  const save = async (next: boolean) => {
    setSaving(true);
    setError(null);
    try {
      await api.putReceiveConfirmation(next);
      setRequired(next);
    } catch (err) {
      showError(err, "Could not save this setting.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <ReceiveConfirmationSwitch
      required={required ?? false}
      disabled={required === null || saving}
      onChange={(next) => void save(next)}
      error={error}
      correlationId={correlationId}
    />
  );
}
