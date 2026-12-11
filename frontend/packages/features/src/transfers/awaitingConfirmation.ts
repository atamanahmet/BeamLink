const AWAITING = "AWAITING_CONFIRMATION";

/**
 * True when a paused row waits for the receiver to answer.
 */
export function isAwaitingAnswer(
  status: string,
  failureReason: string | null,
): boolean {
  return status === "PAUSED" && failureReason === AWAITING;
}

/**
 * Badge text. A row cancelled while it waited was never accepted.
 */
export function transferStatusLabel(
  status: string,
  failureReason: string | null = null,
): string {
  if (isAwaitingAnswer(status, failureReason)) return "WAITING";
  if (status === "CANCELLED" && failureReason === AWAITING) {
    return "NOT ACCEPTED";
  }
  return status;
}
