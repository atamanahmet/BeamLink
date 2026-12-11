import { Button, Group, Modal, Stack, Text } from "@mantine/core";
import type { IncomingRequest } from "@beamlink/core";
import { formatBytes } from "../transfers/transferFormat.ts";

export type IncomingRequestDialogProps = {
  opened: boolean;
  requests: IncomingRequest[];
  senderName: (deviceId: string) => string;
  busyId: string | null;
  onAccept: (request: IncomingRequest) => void;
  onDecline: (request: IncomingRequest) => void;
  onLater: () => void;
};

/**
 * Waiting sends with Accept and Decline.
 */
export function IncomingRequestDialog({
  opened,
  requests,
  senderName,
  busyId,
  onAccept,
  onDecline,
  onLater,
}: IncomingRequestDialogProps) {
  return (
    <Modal
      opened={opened}
      onClose={onLater}
      title="Incoming files"
      centered
      radius="md"
      closeOnClickOutside={false}
    >
      <Stack gap="md">
        {requests.map((request) => (
          <Group
            key={request.id}
            justify="space-between"
            wrap="nowrap"
            gap="sm"
          >
            <Stack gap={2} style={{ minWidth: 0 }}>
              <Text size="sm" fw={600} c="var(--bl-text-primary)" truncate>
                {request.name}
              </Text>
              <Text size="xs" c="var(--bl-text-muted)">
                {request.fileCount === 1 ? "1 file" : `${request.fileCount} files`}
                , {formatBytes(request.totalSize)} from{" "}
                {senderName(request.sourceDeviceId)}
              </Text>
            </Stack>
            <Group gap="xs" wrap="nowrap">
              <Button
                size="xs"
                variant="default"
                disabled={busyId !== null}
                onClick={() => onDecline(request)}
              >
                Decline
              </Button>
              <Button
                size="xs"
                loading={busyId === request.id}
                disabled={busyId !== null}
                onClick={() => onAccept(request)}
              >
                Accept
              </Button>
            </Group>
          </Group>
        ))}
        <Group justify="flex-end">
          <Button variant="subtle" onClick={onLater}>
            Later
          </Button>
        </Group>
      </Stack>
    </Modal>
  );
}
