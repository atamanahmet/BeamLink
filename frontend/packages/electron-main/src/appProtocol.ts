import { net, protocol } from "electron";
import { randomBytes } from "crypto";
import fs from "fs";
import path from "path";
import { pathToFileURL } from "url";
import {
  APP_SCHEME,
  buildCsp,
  injectNonce,
  resolveBundleFile,
} from "./appPage.ts";

/**
 * Declares the app scheme as a standard secure origin. Call before ready.
 */
export function registerAppScheme(): void {
  protocol.registerSchemesAsPrivileged([
    {
      scheme: APP_SCHEME,
      privileges: { standard: true, secure: true, supportFetchAPI: true },
    },
  ]);
}

/**
 * Serves the built renderer on the app scheme with a fresh nonce per page load.
 */
export function serveAppBundle(
  distDir: string,
  connectSrc: () => string,
): void {
  const indexFile = path.join(distDir, "index.html");

  protocol.handle(APP_SCHEME, async (request) => {
    const file = resolveBundleFile(distDir, request.url);
    if (!file) {
      return new Response("Not found", { status: 404 });
    }
    if (file !== indexFile) {
      return net.fetch(pathToFileURL(file).toString());
    }
    const nonce = randomBytes(16).toString("base64");
    const html = await fs.promises.readFile(file, "utf-8");
    return new Response(injectNonce(html, nonce), {
      headers: {
        "content-type": "text/html; charset=utf-8",
        "content-security-policy": buildCsp(connectSrc(), nonce),
      },
    });
  });
}
