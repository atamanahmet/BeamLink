import axios from "axios";
import { parseRetryAfter, problemFromUnknown } from "@beamlink/core";

/**
 * Maps a reset failure to the inline error message.
 */
export function recoveryErrorMessage(err: unknown): string {
  if (!axios.isAxiosError(err) || !err.response) {
    return "Cannot reach the server";
  }
  if (err.response.status === 429) {
    const header = err.response.headers["retry-after"];
    const wait = parseRetryAfter(typeof header === "string" ? header : null);
    if (wait !== null) {
      const unit = wait === 1 ? "second" : "seconds";
      return `Too many attempts. Try again in ${wait} ${unit}.`;
    }
    return "Too many attempts. Try again in a minute.";
  }
  if (err.response.status === 401 || err.response.status === 403) {
    return "Wrong recovery code";
  }
  const problem = problemFromUnknown(err);
  if (problem.detail) {
    return problem.detail;
  }
  return "Something went wrong, try again";
}
