import fs from "fs";
import os from "os";
import path from "path";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import {
  registerAdminTokenHandlers,
  type TokenEncryption,
} from "./adminToken.ts";
import { fakeIpcMain, testAppSender } from "./ipcTestKit.ts";

let dir = "";
let filePath = "";

beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), "beamlink-token-"));
  filePath = path.join(dir, "admin-token.bin");
});

afterEach(() => {
  fs.rmSync(dir, { recursive: true, force: true });
});

/**
 * Registers the handlers with a reversible fake encryption.
 */
function setup(
  backend: "basic_text" | "gnome_libsecret",
  platform: NodeJS.Platform,
  shouldReEncrypt = false,
) {
  let writes = 0;
  const storage: TokenEncryption = {
    isAsyncEncryptionAvailable: async () => true,
    getSelectedStorageBackend: () => backend,
    encryptStringAsync: async (text) => {
      writes++;
      return Buffer.from(`${writes}:${text}`);
    },
    decryptStringAsync: async (data) => ({
      result: data.toString().split(":")[1],
      shouldReEncrypt,
    }),
  };
  const ipc = fakeIpcMain();
  registerAdminTokenHandlers(ipc, {
    appSender: testAppSender,
    storage,
    filePath,
    platform,
  });
  return ipc;
}

describe("admin token handlers", () => {
  test("saves, loads and clears the token", async () => {
    const ipc = setup("gnome_libsecret", "linux");

    expect(await ipc.invoke("auth:save-token", "abc")).toEqual({ ok: true });
    expect(await ipc.invoke("auth:load-token")).toEqual({ ok: true, data: "abc" });
    expect(await ipc.invoke("auth:clear-token")).toEqual({ ok: true });
    expect(await ipc.invoke("auth:load-token")).toEqual({ ok: true, data: null });
  });

  test("does not persist on linux basic_text", async () => {
    const ipc = setup("basic_text", "linux");

    expect(await ipc.invoke("auth:save-token", "abc")).toEqual({
      ok: false,
      code: "ENCRYPTION_UNAVAILABLE",
    });
    expect(fs.existsSync(filePath)).toBe(false);
  });

  test("encrypts again when the key rotated", async () => {
    const ipc = setup("gnome_libsecret", "win32", true);
    await ipc.invoke("auth:save-token", "abc");

    await ipc.invoke("auth:load-token");

    expect(fs.readFileSync(filePath, "utf-8")).toBe("2:abc");
  });

  test("rejects an empty token and a foreign page", async () => {
    const ipc = setup("gnome_libsecret", "win32");

    expect(await ipc.invoke("auth:save-token", "")).toEqual({
      ok: false,
      code: "INVALID_TOKEN",
    });
    expect(
      await ipc.invokeFrom("https://evil.example/", "auth:save-token", "abc"),
    ).toEqual({ ok: false, code: "INVALID_SENDER" });
    expect(fs.existsSync(filePath)).toBe(false);
  });
});
