export const AWAITING_CONFIRMATION = "AWAITING_CONFIRMATION";

export const AWAITING_NOTE = "Waiting for the receiver to accept";

/**
 * True when a paused row waits for the receiver to answer.
 */
export function isAwaitingAnswer(
  status: string,
  failureReason: string | null,
): boolean {
  return status === "PAUSED" && failureReason === AWAITING_CONFIRMATION;
}

/**
 * Badge text. A row cancelled while it waited was never accepted.
 */
export function transferStatusLabel(
  status: string,
  failureReason: string | null = null,
): string {
  if (isAwaitingAnswer(status, failureReason)) return "WAITING";
  if (status === "CANCELLED" && failureReason === AWAITING_CONFIRMATION) {
    return "NOT ACCEPTED";
  }
  return status;
}
