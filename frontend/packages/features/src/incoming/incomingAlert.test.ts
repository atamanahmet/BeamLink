import { describe, expect, test } from "vitest";
import type { IncomingRequest } from "@beamlink/core";
import { incomingToastCopy, unseenRequests } from "./incomingAlert.ts";

/**
 * Builds a request with the fields a test needs.
 */
function request(id: string, over: Partial<IncomingRequest> = {}): IncomingRequest {
  return {
    id,
    type: "SINGLE",
    name: "holiday.zip",
    fileCount: 1,
    totalSize: 2048,
    sourceDeviceId: "d1",
    ...over,
  };
}

describe("unseenRequests", () => {
  test("returns only requests that were not seen", () => {
    const fresh = unseenRequests(new Set(["a"]), [request("a"), request("b")]);
    expect(fresh.map((r) => r.id)).toEqual(["b"]);
  });
});

describe("incomingToastCopy", () => {
  test("names sender, file and size", () => {
    expect(incomingToastCopy(request("a"), "Laptop")).toEqual({
      title: "Laptop wants to send you files",
      body: "holiday.zip (1 file, 2.0 KB)",
    });
  });

  test("counts files of a group", () => {
    const copy = incomingToastCopy(
      request("a", { name: "photos", fileCount: 3 }),
      "Laptop",
    );
    expect(copy.body).toContain("3 files");
  });
});
