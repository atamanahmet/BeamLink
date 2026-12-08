import { Button, Group, Loader, Select, Stack, Text } from "@mantine/core";
import { Timer } from "lucide-react";
import type { TransferExpiryApi } from "@beamlink/core";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";
import { StatusMessage } from "./StatusMessage.tsx";
import { useTransferExpirySettings } from "./useTransferExpirySettings.ts";

/**
 * Must match the choices the backend accepts.
 */
const EXPIRY_CHOICES = [
  { value: "12", label: "12 hours" },
  { value: "24", label: "24 hours" },
  { value: "72", label: "3 days" },
  { value: "168", label: "7 days" },
  { value: "720", label: "30 days" },
];

type TransferExpirySectionProps = {
  api: TransferExpiryApi;
};

/**
 * How long an idle transfer is kept before it expires.
 */
export function TransferExpirySection({ api }: TransferExpirySectionProps) {
  const { state, onChange, onSave } = useTransferExpirySettings(api);
  const saving = state.save === "saving";

  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={Timer}>Idle transfer expiry</SettingsCardTitle>

        <Text size="xs" c="var(--bl-text-muted)">
          A transfer with no progress for this long expires and its partial file
          is deleted. Time counts only while the app is running.
        </Text>

        <Group gap="xs" align="flex-end">
          <Select
            label="Running or queued"
            data={EXPIRY_CHOICES}
            value={state.value ? String(state.value.runningHours) : null}
            onChange={(next) => {
              if (next) onChange({ runningHours: Number(next) });
            }}
            disabled={!state.value}
            allowDeselect={false}
            w={180}
          />
          <Select
            label="Paused"
            data={EXPIRY_CHOICES}
            value={state.value ? String(state.value.pausedHours) : null}
            onChange={(next) => {
              if (next) onChange({ pausedHours: Number(next) });
            }}
            disabled={!state.value}
            allowDeselect={false}
            w={180}
          />
          <Button
            onClick={onSave}
            disabled={!state.value || saving}
            leftSection={
              saving ? <Loader size={16} color="white" type="dots" /> : undefined
            }
          >
            {saving ? "Saving..." : "Save"}
          </Button>
        </Group>

        {state.save === "success" ? (
          <StatusMessage type="success" message="Expiry settings updated." />
        ) : null}
        {state.error ? (
          <StatusMessage
            type="error"
            message={state.error}
            correlationId={state.correlationId}
          />
        ) : null}
      </Stack>
    </SettingsCard>
  );
}
