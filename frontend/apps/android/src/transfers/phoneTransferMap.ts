import type { TransferSummary } from "@beamlink/core";
import {
  AWAITING_CONFIRMATION,
  AWAITING_NOTE,
  isAwaitingAnswer,
  mapTransferErrorCode,
} from "@beamlink/features";

const FINISHED = new Set(["COMPLETED", "FAILED", "CANCELLED"]);
const FINISHED_CAP = 20;

/**
 * True when the job is still in flight.
 */
function isActiveJob(status: string): boolean {
  return status === "ACTIVE" || status === "PAUSED" || status === "PENDING";
}

/**
 * Maps a native send/receive progress state onto TransferSummary.status.
 */
export function toTransferStatus(state: string): string {
  if (state === "sending" || state === "receiving") {
    return "ACTIVE";
  }
  if (state === "paused" || state === "awaiting") {
    return "PAUSED";
  }
  if (state === "completed") {
    return "COMPLETED";
  }
  if (state === "cancelled") {
    return "CANCELLED";
  }
  return "FAILED";
}

/**
 * Badge color for a phone transfer status.
 */
export function statusBadgeColor(status: string): string {
  if (status === "COMPLETED") {
    return "success";
  }
  if (status === "FAILED") {
    return "danger";
  }
  if (status === "ACTIVE") {
    return "brand";
  }
  return "gray";
}

/**
 * Short status word for a phone transfer card.
 */
export function statusWord(
  status: string,
  direction: "send" | "receive",
  failureReason: string | null = null,
): string {
  if (status === "ACTIVE") {
    return direction === "receive" ? "Receiving" : "Sending";
  }
  if (isAwaitingAnswer(status, failureReason)) {
    return "Waiting";
  }
  if (status === "PAUSED") {
    return "Paused";
  }
  if (status === "COMPLETED") {
    return "Done";
  }
  if (status === "CANCELLED") {
    return "Cancelled";
  }
  return "Failed";
}

/**
 * Text under a paused card for its failure reason.
 */
export function pauseNote(failureReason: string): string {
  if (failureReason === AWAITING_CONFIRMATION) {
    return AWAITING_NOTE;
  }
  if (failureReason === "INSUFFICIENT_DISK") {
    return mapTransferErrorCode("INSUFFICIENT_DISK");
  }
  return failureReason;
}

/**
 * Active jobs first, then newest finished, failed, and cancelled. Cap 20.
 */
export function orderPhoneTransfers(
  transfers: TransferSummary[],
): TransferSummary[] {
  const active = transfers.filter((t) => isActiveJob(t.status));
  const finished = transfers
    .filter((t) => FINISHED.has(t.status))
    .sort((a, b) => {
      const at = a.completedAt ? Date.parse(a.completedAt) : 0;
      const bt = b.completedAt ? Date.parse(b.completedAt) : 0;
      return bt - at;
    })
    .slice(0, FINISHED_CAP);
  return [...active, ...finished];
}
