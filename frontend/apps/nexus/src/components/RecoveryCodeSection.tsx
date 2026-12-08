import { useEffect, useState } from "react";
import { Button, Loader, PasswordInput, Stack, Text } from "@mantine/core";
import { KeyRound } from "lucide-react";
import { ConfirmDialog, SettingsCard, SettingsCardTitle } from "@beamlink/features";
import { problemFromUnknown } from "@beamlink/core";
import { fetchMe, regenerateRecoveryCode } from "../api/authApi";
import { recoveryCopy } from "../recoveryCopy.ts";
import { RecoveryCodeReveal } from "./RecoveryCodeReveal.tsx";

/**
 * Settings recovery code status, regenerate, and one-time reveal.
 */
export function RecoveryCodeSection() {
  const [hasCode, setHasCode] = useState<boolean | null>(null);
  const [password, setPassword] = useState("");
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [issued, setIssued] = useState<string | null>(null);

  useEffect(() => {
    void fetchMe()
      .then((me) => setHasCode(me.hasRecoveryCode))
      .catch(() => setHasCode(false));
  }, []);

  const runRegenerate = async () => {
    setPending(true);
    setError(null);
    try {
      const code = await regenerateRecoveryCode(password);
      setIssued(code);
      setHasCode(true);
      setPassword("");
      setConfirmOpen(false);
    } catch (err) {
      setError(problemFromUnknown(err).detail ?? "Could not regenerate.");
    } finally {
      setPending(false);
    }
  };

  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={KeyRound}>
          {recoveryCopy.recoveryLabel}
        </SettingsCardTitle>
        {hasCode === false ? (
          <Text size="xs" c="var(--bl-text-muted)">
            {recoveryCopy.noCodeYet}
          </Text>
        ) : null}
        {issued ? (
          <RecoveryCodeReveal code={issued} warning={recoveryCopy.setupHint} />
        ) : null}
        <PasswordInput
          label={recoveryCopy.currentPassword}
          value={password}
          onChange={(e) => setPassword(e.currentTarget.value)}
          autoComplete="current-password"
        />
        {error ? (
          <Text size="sm" c="var(--bl-danger-text)" role="alert">
            {error}
          </Text>
        ) : null}
        <Button
          w="fit-content"
          disabled={!password}
          onClick={() => setConfirmOpen(true)}
          leftSection={
            pending ? <Loader size={16} color="white" type="dots" /> : undefined
          }
        >
          {recoveryCopy.regenerate}
        </Button>
      </Stack>
      <ConfirmDialog
        open={confirmOpen}
        title={recoveryCopy.regenerateTitle}
        body={recoveryCopy.regenerateBody}
        confirmLabel={recoveryCopy.regenerate}
        confirmColor="danger"
        pending={pending}
        error={error}
        onConfirm={() => void runRegenerate()}
        onCancel={() => {
          if (!pending) setConfirmOpen(false);
        }}
      />
    </SettingsCard>
  );
}
