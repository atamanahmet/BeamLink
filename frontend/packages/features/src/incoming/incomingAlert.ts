import type { IncomingRequest } from "@beamlink/core";
import { formatBytes } from "../transfers/transferFormat.ts";

/**
 * Requests whose id was not seen before.
 */
export function unseenRequests(
  seen: ReadonlySet<string>,
  requests: IncomingRequest[],
): IncomingRequest[] {
  return requests.filter((request) => !seen.has(request.id));
}

/**
 * Title and body of the toast for one waiting request.
 */
export function incomingToastCopy(
  request: IncomingRequest,
  senderName: string,
): { title: string; body: string } {
  const files =
    request.fileCount === 1 ? "1 file" : `${request.fileCount} files`;
  return {
    title: `${senderName} wants to send you files`,
    body: `${request.name} (${files}, ${formatBytes(request.totalSize)})`,
  };
}
