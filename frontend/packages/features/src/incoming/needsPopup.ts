import type { IncomingRequest } from "@beamlink/core";

/**
 * True when a waiting request was not postponed with Later.
 */
export function needsPopup(
  requests: IncomingRequest[],
  postponed: ReadonlySet<string>,
): boolean {
  return requests.some((request) => !postponed.has(request.id));
}
