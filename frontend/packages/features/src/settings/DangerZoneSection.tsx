import { Button, Group, Stack, Text } from "@mantine/core";
import type { SettingsApi } from "@beamlink/core";
import { AlertTriangle } from "lucide-react";
import { TypedConfirmDialog } from "./TypedConfirmDialog.tsx";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";
import { dangerZoneCopy, type ResetTargetKind } from "./dangerZoneCopy.ts";
import { useDangerZoneReset } from "./useDangerZoneReset.ts";

type DangerZoneSectionProps = {
  settingsApi: SettingsApi;
  kind: ResetTargetKind;
  onAfterFactoryReset?: () => void | Promise<void>;
};

/**
 * Danger zone actions for device or nexus reset.
 */
export function DangerZoneSection({
  settingsApi,
  kind,
  onAfterFactoryReset,
}: DangerZoneSectionProps) {
  const {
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
  } = useDangerZoneReset(settingsApi, onAfterFactoryReset);
  const copy = dangerZoneCopy(confirmKind, kind);

  return (
    <SettingsCard tone="danger">
      <Stack gap="md">
        <SettingsCardTitle icon={AlertTriangle} tone="danger">
          Danger zone
        </SettingsCardTitle>
        <Text size="xs" c="var(--bl-text-muted)">
          These actions cannot be undone.
        </Text>
        <Group gap="sm">
          {kind === "device" && settingsApi.reRegister ? (
            <Button
              color="danger"
              variant="light"
              onClick={() => openConfirm("reRegister")}
            >
              Re-register with nexus
            </Button>
          ) : null}
          {kind === "nexus" && settingsApi.resetNetworkData ? (
            <Button
              color="danger"
              variant="light"
              onClick={() => openConfirm("network")}
            >
              Reset network data
            </Button>
          ) : null}
          {settingsApi.factoryReset ? (
            <Button
              color="danger"
              onClick={() => openConfirm("factory")}
            >
              Factory reset
            </Button>
          ) : null}
        </Group>
      </Stack>
      <TypedConfirmDialog
        key={confirmKind ?? "closed"}
        open={confirmKind !== null}
        title={copy.title}
        deleted={copy.deleted}
        kept={copy.kept}
        pending={pending}
        error={error}
        correlationId={correlationId}
        result={result}
        forceAllowed={forceAllowed}
        forceChecked={forceChecked}
        onForceChecked={setForceChecked}
        onConfirm={() => void run()}
        onCancel={close}
      />
    </SettingsCard>
  );
}
