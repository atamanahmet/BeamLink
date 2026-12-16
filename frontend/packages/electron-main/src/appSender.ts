import { APP_INDEX_URL } from "./appPage.ts";

export type AppSenderGuardOptions = {
  packaged: boolean;
  devOrigin: string;
};

export type ExactAppSenderInput = AppSenderGuardOptions & {
  senderUrl: string;
};

/**
 * Returns true when the sender URL is exactly the app page.
 */
export function isExactAppSenderUrl(input: ExactAppSenderInput): boolean {
  let sender: URL;
  let expected: URL;
  try {
    sender = new URL(input.senderUrl);
    expected = new URL(input.packaged ? APP_INDEX_URL : input.devOrigin);
  } catch {
    return false;
  }

  if (input.packaged) {
    return (
      sender.protocol === expected.protocol &&
      sender.host === expected.host &&
      sender.pathname === expected.pathname
    );
  }

  if (sender.origin !== expected.origin) {
    return false;
  }
  const path = sender.pathname === "" ? "/" : sender.pathname;
  return path === "/";
}

type SenderCheckEvent = {
  senderFrame?: { url: string } | null;
  sender?: { mainFrame?: unknown } | null;
};

/**
 * Rejects when the sender is not the app top frame.
 */
export function rejectNonAppSender(
  event: SenderCheckEvent,
  options: AppSenderGuardOptions,
): { ok: false; code: "INVALID_SENDER" } | null {
  const frame = event.senderFrame;
  if (!frame || frame !== event.sender?.mainFrame) {
    return { ok: false, code: "INVALID_SENDER" };
  }
  if (!isExactAppSenderUrl({ ...options, senderUrl: frame.url })) {
    return { ok: false, code: "INVALID_SENDER" };
  }
  return null;
}
