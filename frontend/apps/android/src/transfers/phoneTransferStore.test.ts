import { describe, expect, test } from "vitest";
import { applyProgress, getPhoneTransfers } from "./phoneTransferStore.ts";

describe("applyProgress canResume", () => {
  test("paused send and receive both allow resume", () => {
    applyProgress({
      bytes: 10,
      total: 100,
      state: "paused",
      error: "paused",
      direction: "send",
    });
    applyProgress({
      bytes: 4,
      total: 20,
      state: "paused",
      error: "paused",
      direction: "receive",
    });
    const send = getPhoneTransfers().find((t) => t.id === "send");
    const receive = getPhoneTransfers().find((t) => t.id === "receive");
    expect(send?.canResume).toBe(true);
    expect(receive?.canResume).toBe(true);
  });

  test("active send has no resume", () => {
    applyProgress({
      bytes: 10,
      total: 100,
      state: "sending",
      direction: "send",
    });
    const send = getPhoneTransfers().find((t) => t.id === "send");
    expect(send?.canResume).toBe(false);
  });
});

describe("applyProgress awaiting", () => {
  test("a waiting send shows the waiting reason and has no resume", () => {
    applyProgress({
      bytes: 0,
      total: 100,
      state: "awaiting",
      error: "AWAITING_CONFIRMATION",
      direction: "send",
    });
    const send = getPhoneTransfers().find((t) => t.id === "send");
    expect(send?.status).toBe("PAUSED");
    expect(send?.failureReason).toBe("AWAITING_CONFIRMATION");
    expect(send?.canResume).toBe(false);
  });
});

describe("applyProgress refused by the receiver", () => {
  test("a stall shows stalled and a plain pause does not wait for an answer", () => {
    applyProgress({
      bytes: 5,
      total: 100,
      state: "awaiting",
      error: "STALLED",
      direction: "send",
    });
    let send = getPhoneTransfers().find((t) => t.id === "send");
    expect(send?.stalled).toBe(true);
    expect(send?.failureReason).toBeNull();
    expect(send?.canResume).toBe(false);

    applyProgress({ bytes: 5, total: 100, state: "awaiting", direction: "send" });
    send = getPhoneTransfers().find((t) => t.id === "send");
    expect(send?.stalled).toBe(false);
    expect(send?.failureReason).toBeNull();
    expect(send?.status).toBe("PAUSED");
  });
});
