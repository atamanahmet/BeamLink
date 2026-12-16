import { describe, expect, test } from "vitest";
import { isExactAppSenderUrl } from "./appSender.ts";

const devOrigin = "http://localhost:5174";

/**
 * Checks one sender URL against the packaged or dev app page.
 */
function allows(senderUrl: string, packaged: boolean): boolean {
  return isExactAppSenderUrl({ senderUrl, packaged, devOrigin });
}

describe("isExactAppSenderUrl", () => {
  test("allows the exact packaged page with hash and query", () => {
    expect(allows("app://bundle/index.html", true)).toBe(true);
    expect(allows("app://bundle/index.html#/upload?x=1", true)).toBe(true);
  });

  test("rejects another path, host or scheme when packaged", () => {
    expect(allows("app://bundle/assets/index.html", true)).toBe(false);
    expect(allows("app://evil/index.html", true)).toBe(false);
    expect(allows("file:///C:/app/dist/index.html", true)).toBe(false);
    expect(allows("http://localhost:5174/", true)).toBe(false);
  });

  test("allows the exact dev origin root", () => {
    expect(allows("http://localhost:5174/", false)).toBe(true);
    expect(allows("http://localhost:5174/#/upload", false)).toBe(true);
  });

  test("rejects a sub path and the packaged page in dev", () => {
    expect(allows("http://localhost:5174/evil", false)).toBe(false);
    expect(allows("app://bundle/index.html", false)).toBe(false);
  });

  test("rejects garbage strings", () => {
    expect(allows("not a url", false)).toBe(false);
    expect(allows("", true)).toBe(false);
  });
});
