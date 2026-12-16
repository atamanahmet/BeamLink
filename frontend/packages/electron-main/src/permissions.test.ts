import { describe, expect, test } from "vitest";
import { isAllowedPermission } from "./permissions.ts";

const appSender = { packaged: true, devOrigin: "http://localhost:5174" };
const page = "app://bundle/index.html#/transfers";

describe("isAllowedPermission", () => {
  test("allows what the app uses on the app page", () => {
    expect(isAllowedPermission("notifications", page, appSender)).toBe(true);
    expect(
      isAllowedPermission("clipboard-sanitized-write", page, appSender),
    ).toBe(true);
  });

  test("denies other permissions", () => {
    for (const permission of ["media", "geolocation", "clipboard-read"]) {
      expect(isAllowedPermission(permission, page, appSender)).toBe(false);
    }
  });

  test("denies another page", () => {
    expect(
      isAllowedPermission("notifications", "https://evil.example/", appSender),
    ).toBe(false);
  });
});
