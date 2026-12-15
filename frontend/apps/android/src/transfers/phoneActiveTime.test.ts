import { describe, expect, test } from "vitest";
import { nextActiveMs, startsNewTransfer } from "./phoneActiveTime.ts";

describe("nextActiveMs", () => {
  test("adds the gap while the transfer was active", () => {
    expect(nextActiveMs("ACTIVE", 1000, 5000, 7500)).toBe(3500);
  });

  test("does not count time spent paused", () => {
    expect(nextActiveMs("PAUSED", 1000, 5000, 90000)).toBe(1000);
  });

  test("counts nothing before the first event", () => {
    expect(nextActiveMs("ACTIVE", 0, undefined, 7500)).toBe(0);
  });
});

describe("startsNewTransfer", () => {
  test("an active event after a finished one is a new transfer", () => {
    expect(startsNewTransfer("COMPLETED", "ACTIVE")).toBe(true);
    expect(startsNewTransfer("FAILED", "PAUSED")).toBe(true);
  });

  test("a repeated finished event or a resume is not", () => {
    expect(startsNewTransfer("COMPLETED", "COMPLETED")).toBe(false);
    expect(startsNewTransfer("PAUSED", "ACTIVE")).toBe(false);
  });
});
