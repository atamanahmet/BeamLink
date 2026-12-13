import { Badge } from "@mantine/core";
import { transferStatusLabel } from "./awaitingConfirmation.ts";

/**
 * Maps a transfer status string to a Mantine Badge color.
 */
function statusColor(status: string): string {
  if (status === "COMPLETED") return "success";
  if (status === "FAILED") return "danger";
  if (status === "ACTIVE") return "info";
  if (
    status === "PENDING" ||
    status === "PAUSED" ||
    status === "PARTIAL"
  ) {
    return "warning";
  }
  return "gray";
}

type TransferStatusBadgeProps = {
  status: string;
  failureReason?: string | null;
  stalled?: boolean;
};

/**
 * Status badge using theme role colors when available.
 */
export function TransferStatusBadge({
  status,
  failureReason,
  stalled,
}: TransferStatusBadgeProps) {
  return (
    <Badge color={statusColor(status)} variant="light" size="sm">
      {transferStatusLabel(status, failureReason, stalled)}
    </Badge>
  );
}
