import { Link, useNavigate } from "react-router";
import {
  Alert,
  Anchor,
  Button,
  PasswordInput,
  Stack,
  TextInput,
} from "@mantine/core";
import { ErrorWithRef, TypedConfirmDialog } from "@beamlink/features";
import { AuthCard } from "@beamlink/ui";
import { useEraseAll } from "../hooks/useEraseAll.ts";
import { useResetPassword } from "../hooks/useResetPassword.ts";
import { recoveryCopy } from "../recoveryCopy.ts";
import { RecoveryCodeReveal } from "./RecoveryCodeReveal.tsx";

export const ResetPassword = () => {
  const navigate = useNavigate();
  const {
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
  } = useResetPassword();
  const erase = useEraseAll();

  return (
    <AuthCard
      brand="BeamLink Nexus"
      title={recoveryCopy.resetTitle}
      subtitle={recoveryCopy.resetWarning}
    >
      {newCode ? (
        <RecoveryCodeReveal
          code={newCode}
          requireSaved
          onContinue={() => navigate("/login", { replace: true })}
        />
      ) : (
        <form onSubmit={submit}>
          <Stack gap="md">
            <TextInput
              label={recoveryCopy.recoveryLabel}
              value={code}
              onChange={(e) => setCode(e.currentTarget.value)}
              autoFocus
              required
              disabled={loading}
              size="sm"
            />
            <PasswordInput
              label="Password"
              placeholder="At least 8 characters"
              value={password}
              onChange={(e) => setPassword(e.currentTarget.value)}
              autoComplete="new-password"
              required
              disabled={loading}
              size="sm"
            />
            <PasswordInput
              label="Confirm password"
              placeholder="Repeat password"
              value={confirm}
              onChange={(e) => setConfirm(e.currentTarget.value)}
              autoComplete="new-password"
              required
              disabled={loading}
              size="sm"
            />
            {error ? (
              <Alert color="danger" variant="light">
                <ErrorWithRef message={error} correlationId={correlationId} />
              </Alert>
            ) : null}
            <Button type="submit" fullWidth loading={loading}>
              Reset password
            </Button>
            <Anchor
              component="button"
              type="button"
              size="sm"
              onClick={erase.show}
            >
              {recoveryCopy.lostCodeLink}
            </Anchor>
            <Anchor component={Link} to="/login" size="sm">
              Back to sign in
            </Anchor>
          </Stack>
        </form>
      )}
      <TypedConfirmDialog
        open={erase.open}
        title={recoveryCopy.eraseTitle}
        body={recoveryCopy.eraseBody}
        confirmWord={recoveryCopy.eraseWord}
        confirmLabel={recoveryCopy.eraseTitle}
        pending={erase.pending}
        error={erase.error}
        correlationId={erase.correlationId}
        result={erase.result}
        onConfirm={() => void erase.run()}
        onCancel={erase.close}
      />
    </AuthCard>
  );
};
