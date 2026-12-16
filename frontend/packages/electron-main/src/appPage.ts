import path from "path";

export const APP_SCHEME = "app";
export const APP_HOST = "bundle";
export const APP_INDEX_URL = `${APP_SCHEME}://${APP_HOST}/index.html`;

/**
 * Maps a request URL to a file inside the bundle, or null when it is outside.
 */
export function resolveBundleFile(
  distDir: string,
  requestUrl: string,
): string | null {
  let pathname: string;
  try {
    const url = new URL(requestUrl);
    if (url.protocol !== `${APP_SCHEME}:` || url.host !== APP_HOST) {
      return null;
    }
    pathname = decodeURIComponent(url.pathname);
  } catch {
    return null;
  }
  const file = path.resolve(distDir, `.${pathname}`);
  const relative = path.relative(distDir, file);
  if (!relative || relative.startsWith("..") || path.isAbsolute(relative)) {
    return null;
  }
  return file;
}

/**
 * Builds the content security policy of the packaged page.
 */
export function buildCsp(connectSrc: string, nonce: string): string {
  return [
    "default-src 'self'",
    "script-src 'self'",
    `style-src 'self' 'nonce-${nonce}'`,
    "style-src-attr 'unsafe-inline'",
    `connect-src ${connectSrc}`,
    "img-src 'self' data:",
    "font-src 'self' data:",
    "object-src 'none'",
    "base-uri 'none'",
    "form-action 'none'",
    "frame-ancestors 'none'",
  ].join("; ");
}

/**
 * Puts the style nonce in the page head so the renderer can read it.
 */
export function injectNonce(html: string, nonce: string): string {
  return html.replace(
    "<head>",
    `<head>\n    <meta property="csp-nonce" content="${nonce}">`,
  );
}
