import type { IpcMain, SafeStorage } from "electron";
import fs from "fs";
import {
  rejectNonAppSender,
  type AppSenderGuardOptions,
} from "./appSender.ts";

export type TokenEncryption = Pick<
  SafeStorage,
  | "isAsyncEncryptionAvailable"
  | "encryptStringAsync"
  | "decryptStringAsync"
  | "getSelectedStorageBackend"
>;

export type AdminTokenOptions = {
  appSender: AppSenderGuardOptions;
  storage: TokenEncryption;
  filePath: string;
  platform?: NodeJS.Platform;
};

/**
 * Registers the save, load and clear handlers of the stored admin token.
 */
export function registerAdminTokenHandlers(
  ipcMain: Pick<IpcMain, "handle">,
  options: AdminTokenOptions,
): void {
  const { appSender, storage, filePath } = options;
  const platform = options.platform ?? process.platform;

  /**
   * False when encryption is missing or only obscures the value.
   */
  async function canEncrypt(): Promise<boolean> {
    if (!(await storage.isAsyncEncryptionAvailable())) {
      return false;
    }
    return !(
      platform === "linux" &&
      storage.getSelectedStorageBackend() === "basic_text"
    );
  }

  /**
   * Encrypts the token and writes it to disk.
   */
  async function write(token: string): Promise<void> {
    await fs.promises.writeFile(
      filePath,
      await storage.encryptStringAsync(token),
    );
  }

  ipcMain.handle("auth:save-token", async (event, token: unknown) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    if (typeof token !== "string" || token.length === 0) {
      return { ok: false as const, code: "INVALID_TOKEN" };
    }
    if (!(await canEncrypt())) {
      return { ok: false as const, code: "ENCRYPTION_UNAVAILABLE" };
    }
    await write(token);
    return { ok: true as const };
  });

  ipcMain.handle("auth:load-token", async (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    let encrypted: Buffer;
    try {
      encrypted = await fs.promises.readFile(filePath);
    } catch {
      return { ok: true as const, data: null };
    }
    if (!(await canEncrypt())) {
      return { ok: false as const, code: "ENCRYPTION_UNAVAILABLE" };
    }
    try {
      const { result, shouldReEncrypt } =
        await storage.decryptStringAsync(encrypted);
      if (shouldReEncrypt) {
        await write(result);
      }
      return { ok: true as const, data: result };
    } catch {
      return { ok: true as const, data: null };
    }
  });

  ipcMain.handle("auth:clear-token", async (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    await fs.promises.rm(filePath, { force: true });
    return { ok: true as const };
  });
}
