import { Group, Loader, Stack, Text } from "@mantine/core";
import { Activity } from "lucide-react";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

type BackendHealthSectionProps = {
  backendOnline: boolean | null;
};

/**
 * Shows backend online or offline status.
 */
export function BackendHealthSection({
  backendOnline,
}: BackendHealthSectionProps) {
  return (
    <SettingsCard>
      <Stack gap="sm">
        <SettingsCardTitle icon={Activity}>
          Backend
        </SettingsCardTitle>
        {backendOnline === null ? (
          <Group gap={4}>
            <Loader size={12} color="brand" type="dots" />
            <Text size="xs" c="var(--bl-text-muted)">
              Checking...
            </Text>
          </Group>
        ) : backendOnline ? (
          <Group gap={6}>
            <span
              style={{
                width: 8,
                height: 8,
                borderRadius: "50%",
                backgroundColor: "var(--bl-success)",
                display: "inline-block",
              }}
            />
            <Text size="xs" c="var(--bl-success-text)">
              Online
            </Text>
          </Group>
        ) : (
          <Group gap={6}>
            <span
              style={{
                width: 8,
                height: 8,
                borderRadius: "50%",
                backgroundColor: "var(--bl-danger)",
                display: "inline-block",
              }}
            />
            <Text size="xs" c="var(--bl-danger-text)">
              Offline
            </Text>
          </Group>
        )}
      </Stack>
    </SettingsCard>
  );
}
