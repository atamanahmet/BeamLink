import type { Session } from "electron";
import {
  isExactAppSenderUrl,
  type AppSenderGuardOptions,
} from "./appSender.ts";

const ALLOWED_PERMISSIONS = new Set([
  "notifications",
  "clipboard-sanitized-write",
]);

/**
 * Returns true when the app page asks for a permission it uses.
 */
export function isAllowedPermission(
  permission: string,
  pageUrl: string,
  appSender: AppSenderGuardOptions,
): boolean {
  return (
    ALLOWED_PERMISSIONS.has(permission) &&
    isExactAppSenderUrl({ ...appSender, senderUrl: pageUrl })
  );
}

/**
 * Denies every browser permission except the ones the app uses.
 */
export function restrictPermissions(
  session: Session,
  appSender: AppSenderGuardOptions,
): void {
  session.setPermissionRequestHandler((webContents, permission, callback) => {
    callback(
      isAllowedPermission(permission, webContents.getURL(), appSender),
    );
  });
  session.setPermissionCheckHandler((webContents, permission) =>
    isAllowedPermission(permission, webContents?.getURL() ?? "", appSender),
  );
}
