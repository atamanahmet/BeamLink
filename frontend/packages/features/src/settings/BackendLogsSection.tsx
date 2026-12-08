import { Button, Loader, Stack, Text } from "@mantine/core";
import { ScrollText } from "lucide-react";
import type { LogState } from "./types.ts";
import { StatusMessage } from "./StatusMessage.tsx";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

type BackendLogsSectionProps = {
  log: LogState;
  onOpenLogs: () => void;
};

/**
 * Backend logs open action and error message.
 */
export function BackendLogsSection({
  log,
  onOpenLogs,
}: BackendLogsSectionProps) {
  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={ScrollText}>
          Backend Logs
        </SettingsCardTitle>

        <Text size="sm" c="var(--bl-text-muted)">
          Opens the backend log file in your system's default application.
        </Text>

        <Stack gap="sm">
          <Button
            variant="light"
            color="brand"
            onClick={onOpenLogs}
            disabled={log.opening}
            w="fit-content"
            leftSection={
              log.opening ? (
                <Loader size={16} color="brand" type="dots" />
              ) : (
                <ScrollText size={16} />
              )
            }
          >
            Open Logs
          </Button>
          {log.error ? (
            <StatusMessage
              type="error"
              message={log.error}
              correlationId={log.correlationId}
            />
          ) : null}
        </Stack>
      </Stack>
    </SettingsCard>
  );
}
