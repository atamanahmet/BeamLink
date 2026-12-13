import { describe, expect, test } from "vitest";
import {
  pauseNote,
  statusBadgeColor,
  statusWord,
  toTransferStatus,
} from "./phoneTransferMap.ts";

describe("toTransferStatus", () => {
  test("maps native progress states", () => {
    expect(toTransferStatus("sending")).toBe("ACTIVE");
    expect(toTransferStatus("receiving")).toBe("ACTIVE");
    expect(toTransferStatus("paused")).toBe("PAUSED");
    expect(toTransferStatus("completed")).toBe("COMPLETED");
    expect(toTransferStatus("cancelled")).toBe("CANCELLED");
    expect(toTransferStatus("error")).toBe("FAILED");
  });

  test("a send that waits for the receiver is paused", () => {
    expect(toTransferStatus("awaiting")).toBe("PAUSED");
  });
});

describe("statusBadgeColor", () => {
  test("maps status to badge color", () => {
    expect(statusBadgeColor("COMPLETED")).toBe("success");
    expect(statusBadgeColor("FAILED")).toBe("danger");
    expect(statusBadgeColor("ACTIVE")).toBe("brand");
    expect(statusBadgeColor("PAUSED")).toBe("gray");
  });
});

describe("statusWord", () => {
  test("uses send and receive words", () => {
    expect(statusWord("ACTIVE", "send")).toBe("Sending");
    expect(statusWord("ACTIVE", "receive")).toBe("Receiving");
    expect(statusWord("COMPLETED", "send")).toBe("Done");
    expect(statusWord("FAILED", "receive")).toBe("Failed");
  });

  test("says Waiting while the receiver has not answered", () => {
    expect(statusWord("PAUSED", "send", "AWAITING_CONFIRMATION")).toBe("Waiting");
    expect(statusWord("PAUSED", "send", "paused")).toBe("Paused");
  });
});

describe("pauseNote", () => {
  test("explains waiting and keeps other reasons", () => {
    expect(pauseNote("AWAITING_CONFIRMATION")).toBe("Waiting for the receiver to accept");
    expect(pauseNote("some reason")).toBe("some reason");
  });
});
