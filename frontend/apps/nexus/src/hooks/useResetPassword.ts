import { useState, type FormEvent } from "react";
import { problemFromUnknown } from "@beamlink/core";
import { resetPassword } from "../api/authApi";
import { recoveryErrorMessage } from "../recoveryErrorMessage.ts";

/**
 * Form state of the password reset. newCode is set when it succeeded.
 */
export function useResetPassword() {
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState("");
  const [correlationId, setCorrelationId] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [newCode, setNewCode] = useState<string | null>(null);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setError("");
    setCorrelationId(null);
    if (password.length < 8) {
      setError("Password must be at least 8 characters.");
      return;
    }
    if (password !== confirm) {
      setError("Passwords do not match.");
      return;
    }
    setLoading(true);
    try {
      setNewCode(await resetPassword(code, password));
    } catch (err) {
      setError(recoveryErrorMessage(err));
      setCorrelationId(problemFromUnknown(err).correlationId);
    } finally {
      setLoading(false);
    }
  };

  return {
    code,
    setCode,
    password,
    setPassword,
    confirm,
    setConfirm,
    error,
    correlationId,
    loading,
    newCode,
    submit,
  };
}
