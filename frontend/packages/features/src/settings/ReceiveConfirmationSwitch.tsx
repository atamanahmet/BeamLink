import { Group, Stack, Switch, Text } from "@mantine/core";
import { StatusMessage } from "./StatusMessage.tsx";
import { SettingsCard } from "./SettingsCard.tsx";

export type ReceiveConfirmationSwitchProps = {
  required: boolean;
  onChange: (required: boolean) => void;
  disabled?: boolean;
  error?: string | null;
  correlationId?: string | null;
};

/**
 * Ask before receiving switch for settings and first run.
 */
export function ReceiveConfirmationSwitch({
  required,
  onChange,
  disabled = false,
  error = null,
  correlationId = null,
}: ReceiveConfirmationSwitchProps) {
  return (
    <SettingsCard>
      <Stack gap="sm">
        <Group justify="space-between" align="flex-start" wrap="nowrap">
          <Stack gap={4}>
            <Text size="sm" fw={600} c="var(--bl-text-primary)">
              Ask before receiving files
            </Text>
            <Text size="xs" c="var(--bl-text-muted)">
              Nothing is saved until you accept
            </Text>
          </Stack>
          <Switch
            checked={required}
            disabled={disabled}
            onChange={(event) => onChange(event.currentTarget.checked)}
            aria-label="Ask before receiving files"
          />
        </Group>
        {error ? (
          <StatusMessage
            type="error"
            message={error}
            correlationId={correlationId}
          />
        ) : null}
      </Stack>
    </SettingsCard>
  );
}
