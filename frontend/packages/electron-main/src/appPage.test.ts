import path from "path";
import { describe, expect, test } from "vitest";
import { buildCsp, injectNonce, resolveBundleFile } from "./appPage.ts";

const distDir = path.resolve("/app/dist");

describe("resolveBundleFile", () => {
  test("maps a bundle URL to a file in dist", () => {
    expect(resolveBundleFile(distDir, "app://bundle/assets/a%20b.js")).toBe(
      path.join(distDir, "assets", "a b.js"),
    );
  });

  test("rejects paths that leave dist", () => {
    expect(
      resolveBundleFile(distDir, "app://bundle/..%2f..%2fsecret.txt"),
    ).toBeNull();
    expect(resolveBundleFile(distDir, "app://bundle/")).toBeNull();
  });

  test("rejects another host, scheme or broken escape", () => {
    expect(resolveBundleFile(distDir, "app://evil/index.html")).toBeNull();
    expect(resolveBundleFile(distDir, "file://bundle/index.html")).toBeNull();
    expect(resolveBundleFile(distDir, "app://bundle/%E0%A4%A")).toBeNull();
  });
});

describe("buildCsp", () => {
  test("allows only the nonce for style elements and no inline script", () => {
    const csp = buildCsp("http://localhost:9090", "abc");
    expect(csp).toContain("style-src 'self' 'nonce-abc';");
    expect(csp).toContain("script-src 'self';");
    expect(csp).toContain("connect-src http://localhost:9090;");
  });
});

describe("injectNonce", () => {
  test("adds the nonce meta first in head", () => {
    expect(injectNonce("<head><title>x</title></head>", "abc")).toBe(
      '<head>\n    <meta property="csp-nonce" content="abc"><title>x</title></head>',
    );
  });
});
