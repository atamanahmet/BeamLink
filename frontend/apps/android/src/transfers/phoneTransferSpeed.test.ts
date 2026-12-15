import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { applyProgress, getPhoneTransfers } from "./phoneTransferStore.ts";

function send() {
  return getPhoneTransfers().find((t) => t.id === "send");
}

describe("phone transfer active time", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  test("keeps the active time after completion and restarts for the next send", () => {
    vi.setSystemTime(0);
    applyProgress({ bytes: 0, total: 100, state: "sending", direction: "send" });
    vi.setSystemTime(2000);
    applyProgress({ bytes: 40, total: 100, state: "sending", direction: "send" });
    expect(send()?.activeTransferMs).toBe(2000);

    vi.setSystemTime(10000);
    applyProgress({ bytes: 40, total: 100, state: "paused", direction: "send" });
    vi.setSystemTime(60000);
    applyProgress({ bytes: 40, total: 100, state: "sending", direction: "send" });
    vi.setSystemTime(62000);
    applyProgress({ bytes: 100, total: 100, state: "completed", direction: "send" });
    expect(send()?.status).toBe("COMPLETED");
    expect(send()?.activeTransferMs).toBe(10000 + 2000);

    vi.setSystemTime(70000);
    applyProgress({ bytes: 0, total: 50, state: "sending", direction: "send" });
    expect(send()?.activeTransferMs).toBe(0);
    expect(send()?.confirmedBytes).toBe(0);
  });
});
