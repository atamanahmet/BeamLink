import { describe, expect, it } from "vitest";
import { transferStatusLabel } from "./awaitingConfirmation.ts";

describe("transferStatusLabel", () => {
  it("names a waiting row and a row that was never accepted", () => {
    expect(transferStatusLabel("PAUSED", "AWAITING_CONFIRMATION")).toBe("WAITING");
    expect(transferStatusLabel("CANCELLED", "AWAITING_CONFIRMATION")).toBe(
      "NOT ACCEPTED",
    );
  });

  it("keeps other statuses", () => {
    expect(transferStatusLabel("PAUSED", "INSUFFICIENT_DISK")).toBe("PAUSED");
    expect(transferStatusLabel("ACTIVE", null)).toBe("ACTIVE");
    expect(transferStatusLabel("PAUSED", null, true)).toBe("STALLED");
    expect(transferStatusLabel("ACTIVE", null, true)).toBe("ACTIVE");
  });
});
