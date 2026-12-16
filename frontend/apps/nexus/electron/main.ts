import { app, dialog, ipcMain, safeStorage } from "electron";
import {
  registerAdminTokenHandlers,
  rejectNonAppSender,
  runDesktopApp,
} from "@beamlink/electron-main";
import path from "path";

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

registerAdminTokenHandlers(ipcMain, {
  appSender,
  storage: safeStorage,
  filePath: path.join(app.getPath("userData"), "admin-token.bin"),
});

ipcMain.handle("select-files-and-directories", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openFile", "openDirectory", "multiSelections"],
  });
  return result.filePaths;
});
