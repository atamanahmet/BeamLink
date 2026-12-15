import { describe, expect, test } from "vitest";
import type { TransferSummary } from "@beamlink/core";
import { formatSpeed } from "./transferGrouping.ts";

function row(patch: Partial<TransferSummary>): TransferSummary {
  return {
    id: "1",
    dispatchId: null,
    type: "SINGLE",
    name: "n",
    status: "ACTIVE",
    totalSize: 125_000_000,
    confirmedBytes: 125_000_000,
    totalFiles: 1,
    sourceDeviceId: null,
    targetDeviceId: "t",
    targetIp: "127.0.0.1",
    targetPort: 1,
    createdAt: "2026-01-01T00:00:00Z",
    completedAt: null,
    activeTransferMs: 10_000,
    failureReason: null,
    pausedBy: null,
    stalled: false,
    canResume: false,
    speedLimitMbps: null,
    effectiveLimitMbps: null,
    ...patch,
  };
}

describe("formatSpeed", () => {
  test("shows the average while active and keeps it after completion", () => {
    expect(formatSpeed(row({ status: "ACTIVE" }), "Mb/s")).toBe("100 Mb/s");
    expect(formatSpeed(row({ status: "COMPLETED" }), "Mb/s")).toBe("100 Mb/s");
  });

  test("a batch or folder shows the mean of its files, not bytes over time", () => {
    const group = row({ type: "BATCH", activeTransferMs: 0, averageSpeedMbps: 55 });
    expect(formatSpeed(group, "Mb/s")).toBe("55.0 Mb/s");
    expect(formatSpeed({ ...group, status: "COMPLETED" }, "Mb/s")).toBe("55.0 Mb/s");
    expect(formatSpeed({ ...group, status: "PAUSED" }, "Mb/s")).toBe("");
  });

  test("shows nothing for other states, no bytes, or under one second", () => {
    expect(formatSpeed(row({ status: "PAUSED" }), "Mb/s")).toBe("");
    expect(formatSpeed(row({ status: "FAILED" }), "Mb/s")).toBe("");
    expect(formatSpeed(row({ confirmedBytes: 0 }), "Mb/s")).toBe("");
    expect(formatSpeed(row({ activeTransferMs: 900 }), "Mb/s")).toBe("");
  });
});
