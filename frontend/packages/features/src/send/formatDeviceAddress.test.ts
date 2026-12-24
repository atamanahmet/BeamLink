import { describe, expect, it } from "vitest";
import { formatDeviceAddress } from "./formatDeviceAddress.ts";

describe("formatDeviceAddress", () => {
  it("joins ip and tls port", () => {
    expect(formatDeviceAddress("10.0.0.2", 9091)).toBe("10.0.0.2:9091");
  });

  it("returns the ip alone when no tls port is listed", () => {
    expect(formatDeviceAddress("10.0.0.2", null)).toBe("10.0.0.2");
    expect(formatDeviceAddress("10.0.0.2")).toBe("10.0.0.2");
  });
});
