import { describe, expect, it } from "vitest";
import type { IncomingRequest } from "@beamlink/core";
import { needsPopup } from "./needsPopup.ts";

const request = (id: string): IncomingRequest => ({
  id,
  type: "SINGLE",
  name: id,
  fileCount: 1,
  totalSize: 1,
  sourceDeviceId: "peer",
});

describe("needsPopup", () => {
  it("opens again only for a request that was not postponed", () => {
    const postponed = new Set(["a"]);
    expect(needsPopup([request("a")], postponed)).toBe(false);
    expect(needsPopup([request("a"), request("b")], postponed)).toBe(true);
    expect(needsPopup([], new Set())).toBe(false);
  });
});
