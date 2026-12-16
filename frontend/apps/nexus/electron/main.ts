import { app, dialog, ipcMain, safeStorage } from "electron";
import { rejectNonAppSender, runDesktopApp } from "@beamlink/electron-main";
import path from "path";
import fs from "fs";

const { appSender, getWindow } = runDesktopApp({
  name: "nexus",
  label: "Nexus",
  mainDir: __dirname,
  devPort: 5173,
  backendPort: 7472,
  uiSecretEnv: "NEXUS_UI_SECRET",
  autostart: {
    appId: "com.beamlink.nexus",
    displayName: "Beamlink Nexus",
    desktopFileName: "beamlink-nexus.desktop",
  },
});

/**
 * Returns the encrypted admin token file path under userData.
 */
function authTokenPath(): string {
  return path.join(app.getPath("userData"), "admin-token.bin");
}

ipcMain.handle("auth:save-token", (event, token: unknown) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  if (typeof token !== "string" || token.length === 0) {
    return { ok: false as const, code: "INVALID_TOKEN" };
  }
  if (!safeStorage.isEncryptionAvailable()) {
    return { ok: false as const, code: "ENCRYPTION_UNAVAILABLE" };
  }
  fs.writeFileSync(authTokenPath(), safeStorage.encryptString(token));
  return { ok: true as const };
});

ipcMain.handle("auth:load-token", (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const file = authTokenPath();
  if (!fs.existsSync(file)) {
    return { ok: true as const, data: null };
  }
  if (!safeStorage.isEncryptionAvailable()) {
    return { ok: false as const, code: "ENCRYPTION_UNAVAILABLE" };
  }
  try {
    const encrypted = fs.readFileSync(file);
    return { ok: true as const, data: safeStorage.decryptString(encrypted) };
  } catch {
    return { ok: true as const, data: null };
  }
});

ipcMain.handle("auth:clear-token", (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const file = authTokenPath();
  if (fs.existsSync(file)) {
    fs.unlinkSync(file);
  }
  return { ok: true as const };
});

ipcMain.handle("select-files-and-directories", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openFile", "openDirectory", "multiSelections"],
  });
  return result.filePaths;
});
