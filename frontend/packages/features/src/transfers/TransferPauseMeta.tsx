import { Text } from "@mantine/core";
import type { PauseOwner } from "@beamlink/core";
import { AWAITING_NOTE, isAwaitingAnswer } from "./awaitingConfirmation.ts";
import { resolveTransferPeerId } from "./resolveTransferPeerId.ts";

export type TransferPauseMetaProps = {
  status: string;
  failureReason: string | null;
  pausedBy: PauseOwner | null;
  stalled: boolean;
  canResume: boolean;
  peerOnline: boolean;
  localDeviceId?: string | null;
  sourceDeviceId?: string | null;
  targetDeviceId?: string | null;
};

/**
 * Pause owner text, resume reason, and source-pause warning for target.
 */
export function TransferPauseMeta({
  status,
  failureReason,
  pausedBy,
  stalled,
  canResume,
  peerOnline,
  localDeviceId = null,
  sourceDeviceId = null,
  targetDeviceId = null,
}: TransferPauseMetaProps) {
  if (status !== "PAUSED") return null;

  if (isAwaitingAnswer(status, failureReason)) {
    return (
      <Text size="xs" c="var(--bl-warning-text)">
        {AWAITING_NOTE}
      </Text>
    );
  }

  const peerId = resolveTransferPeerId(
    localDeviceId,
    sourceDeviceId,
    targetDeviceId,
  );
  const isTargetSide =
    sourceDeviceId != null && peerId != null && peerId === sourceDeviceId;

  const ownerLabel = stalled
    ? "Stalled, no data received"
    : pausedBy === "SOURCE"
      ? "Paused by source"
      : pausedBy === "TARGET"
        ? "Paused by target"
        : "Paused";

  let resumeReason: string | null = null;
  if (!canResume) {
    if (!peerOnline) resumeReason = "Peer offline";
    else resumeReason = "Resume not allowed";
  }

  return (
    <>
      <Text size="xs" c="var(--bl-text-secondary)">
        {ownerLabel}
      </Text>
      {resumeReason ? (
        <Text size="xs" c="var(--bl-danger-text)">
          {resumeReason}
        </Text>
      ) : null}
      {isTargetSide && pausedBy === "SOURCE" ? (
        <Text size="xs" c="var(--bl-warning-text)">
          Source paused this transfer
        </Text>
      ) : null}
    </>
  );
}
