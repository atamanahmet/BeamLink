/**
 * Reads the page style nonce and shares it with libraries that add style tags.
 */
function readStyleNonce(): string | undefined {
  if (typeof document === "undefined") {
    return undefined;
  }
  const nonce = document.querySelector<HTMLMetaElement>(
    'meta[property="csp-nonce"]',
  )?.content;
  (globalThis as { __webpack_nonce__?: string }).__webpack_nonce__ = nonce;
  return nonce;
}

const styleNonce = readStyleNonce();

export const getStyleNonce = styleNonce ? () => styleNonce : undefined;
