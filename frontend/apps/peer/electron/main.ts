import { dialog, ipcMain } from "electron";
import { rejectNonAppSender, runDesktopApp } from "@beamlink/electron-main";

const { appSender, getWindow } = runDesktopApp({
  name: "peer",
  label: "Peer",
  mainDir: __dirname,
  devPort: 5174,
  backendPort: 9090,
  uiSecretEnv: "PEER_UI_SECRET",
  autostart: {
    appId: "com.beamlink.peer",
    displayName: "Beamlink Peer",
    desktopFileName: "beamlink-peer.desktop",
  },
});

ipcMain.handle("select-file", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openFile"],
  });
  return result.filePaths[0] ?? null;
});

ipcMain.handle("select-directory", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openDirectory"],
  });
  return result.filePaths[0] ?? null;
});

ipcMain.handle("select-files", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openFile", "multiSelections"],
  });
  return result.filePaths;
});

ipcMain.handle("select-directories", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openDirectory", "multiSelections"],
  });
  return result.filePaths;
});

ipcMain.handle("select-files-and-directories", async (event) => {
  const bad = rejectNonAppSender(event, appSender);
  if (bad) return bad;
  const result = await dialog.showOpenDialog(getWindow()!, {
    properties: ["openFile", "openDirectory", "multiSelections"],
  });
  return result.filePaths;
});
