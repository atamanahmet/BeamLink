const FINISHED = new Set(["COMPLETED", "FAILED", "CANCELLED"]);

/**
 * True when an event begins a new transfer in a row that held a finished one.
 */
export function startsNewTransfer(
  prevStatus: string,
  nextStatus: string,
): boolean {
  return FINISHED.has(prevStatus) && !FINISHED.has(nextStatus);
}

/**
 * Adds the time since the last event while the transfer was active. Paused time is not counted.
 */
export function nextActiveMs(
  prevStatus: string,
  prevMs: number,
  lastEventAt: number | undefined,
  now: number,
): number {
  if (prevStatus !== "ACTIVE" || lastEventAt === undefined) {
    return prevMs;
  }
  return prevMs + Math.max(0, now - lastEventAt);
}
