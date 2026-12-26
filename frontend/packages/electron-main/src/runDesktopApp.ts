import { app, dialog, ipcMain, session, type BrowserWindow } from "electron";
import { randomBytes } from "crypto";
import fs from "fs";
import path from "path";
import { createAppTray } from "./appTray.ts";
import {
  appIconPath,
  createAppWindow,
  registerWindowHandlers,
} from "./appWindow.ts";
import { registerAppScheme, serveAppBundle } from "./appProtocol.ts";
import {
  rejectNonAppSender,
  type AppSenderGuardOptions,
} from "./appSender.ts";
import { createAutostart, type AutostartOptions } from "./autostart.ts";
import {
  createBackendProcess,
  startupErrorPath,
  waitForBackend,
  waitForRuntimePort,
  type BackendStatus,
} from "./backendProcess.ts";
import { restrictPermissions } from "./permissions.ts";
import { registerFileHandlers } from "./registerFileHandlers.ts";

export type DesktopAppOptions = {
  name: "peer" | "nexus";
  label: "Peer" | "Nexus";
  mainDir: string;
  uiSecretEnv: "PEER_UI_SECRET" | "NEXUS_UI_SECRET";
  autostart: AutostartOptions;
};

export type DesktopApp = {
  appSender: AppSenderGuardOptions;
  getWindow: () => BrowserWindow | null;
};

/**
 * Injects the UI secret on requests to the local backend.
 */
function installUiSecretHeader(port: number, secret: string): void {
  const filter = {
    urls: [`http://localhost:${port}/*`, `http://127.0.0.1:${port}/*`],
  };
  session.defaultSession.webRequest.onBeforeSendHeaders(filter, (details, callback) => {
    const requestHeaders = { ...details.requestHeaders };
    requestHeaders["X-UI-Secret"] = secret;
    callback({ requestHeaders });
  });
}

/**
 * Wires the window, tray, IPC handlers and bundled backend of a desktop app.
 */
export function runDesktopApp(options: DesktopAppOptions): DesktopApp {
  const packaged = process.env.NODE_ENV !== "development";
  const appSender: AppSenderGuardOptions = {
    packaged,
    devOrigin: packaged
      ? ""
      : new URL(process.env.VITE_DEV_SERVER_URL ?? "").origin,
  };
  registerAppScheme();

  /**
   * Per-launch UI secret for local backend API calls.
   */
  const uiSecret = randomBytes(32).toString("hex");

  let mainWindow: BrowserWindow | null = null;
  let backend: ReturnType<typeof createBackendProcess> | null = null;
  let isQuitting = false;
  let backendState: BackendStatus = { status: "starting" };
  const getWindow = () => mainWindow;
  const sendStatus = (status: BackendStatus) => {
    backendState = status;
    mainWindow?.webContents.send("backend-status", status);
  };
  const autostart = createAutostart(app, options.autostart);

  registerFileHandlers(ipcMain, appSender);
  registerWindowHandlers(ipcMain, appSender, getWindow);

  ipcMain.handle("autostart:get", (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    return autostart.getAutostart();
  });

  ipcMain.handle("autostart:set", (event, enabled: unknown) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    if (typeof enabled !== "boolean") {
      return { ok: false as const, code: "INVALID_AUTOSTART" };
    }
    return autostart.setAutostart(enabled);
  });

  ipcMain.handle("get-backend-status", (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    return backendState;
  });

  if (!app.requestSingleInstanceLock()) {
    app.quit();
  } else {
    app.on("second-instance", () => {
      if (!mainWindow) {
        return;
      }
      if (mainWindow.isMinimized()) {
        mainWindow.restore();
      }
      mainWindow.show();
      mainWindow.focus();
      if (process.platform === "darwin") {
        app.dock?.show();
      }
    });

    app.whenReady().then(async () => {
      restrictPermissions(session.defaultSession, appSender);
      let connectSrc = "'none'";
      if (appSender.packaged) {
        serveAppBundle(
          path.join(options.mainDir, "../dist"),
          () => connectSrc,
        );
      }

      const development = process.env.NODE_ENV === "development";
      const devResources = path.resolve(options.mainDir, "../../../../resources");
      const resourcesDir = development
        ? path.join(devResources, options.name)
        : process.resourcesPath;
      const jreDir = development
        ? path.join(devResources, "jre")
        : path.join(process.resourcesPath, "jre");
      const runtimeDir = development
        ? path.join(devResources, options.name)
        : path.join(app.getPath("appData"), "BeamLink", options.label);

      const runtimeSubdirs = ["data/database", "data/uploads", "logs"];
      for (const dir of runtimeSubdirs) {
        fs.mkdirSync(path.join(runtimeDir, dir), { recursive: true });
      }

      if (process.platform === "darwin") {
        app.dock?.setIcon(path.join(options.mainDir, "../assets/icon.png"));
      }

      mainWindow = createAppWindow({
        mainDir: options.mainDir,
        appSender,
        isQuitting: () => isQuitting,
        onSessionEnd: () => {
          isQuitting = true;
        },
      });
      createAppTray({
        iconPath: appIconPath(options.mainDir),
        tooltip: `BeamLink ${options.label}`,
        getWindow,
        onQuit: () => {
          isQuitting = true;
          app.quit();
        },
      });
      autostart.syncLinuxDesktopExec().catch((error) => {
        console.error("[autostart] desktop file sync failed:", error);
      });

      // Show window immediately so StartupScreen is visible while backend starts
      mainWindow.once("ready-to-show", () => {
        if (process.argv.includes("--hidden")) {
          return;
        }
        mainWindow?.show();
        mainWindow?.focus();
        if (process.platform === "darwin") app.dock?.show();
      });

      const backendProcess = createBackendProcess({
        jreDir,
        jarPath: path.join(
          resourcesDir,
          "backend",
          `beamlink-${options.name}.jar`,
        ),
        workingDir: path.join(resourcesDir, "backend"),
        runtimeDir,
        env: { ...process.env, [options.uiSecretEnv]: uiSecret },
        onStatus: sendStatus,
        isQuitting: () => isQuitting,
      });
      backend = backendProcess;

      const runtimeFile = path.join(runtimeDir, `${options.name}-runtime.json`);
      await fs.promises.rm(runtimeFile, { force: true });
      await fs.promises.rm(startupErrorPath(runtimeDir), { force: true });
      backendProcess.start();

      const port = await waitForRuntimePort(
        runtimeFile,
        backendProcess.isRunning,
      );
      if (port === null) {
        if (backendProcess.isRunning()) {
          sendStatus({
            status: "error",
            message: "Backend did not report its port after 60 seconds.",
          });
        }
        return;
      }
      installUiSecretHeader(port, uiSecret);
      if (appSender.packaged) {
        connectSrc = `http://localhost:${port}`;
        mainWindow.webContents.reload();
      }

      try {
        const ok = await waitForBackend(
          `http://localhost:${port}/actuator/health`,
          { "X-UI-Secret": uiSecret },
          sendStatus,
          backendProcess.isRunning,
        );
        if (ok) {
          sendStatus({ status: "ready", backendUrl: `http://localhost:${port}` });
        } else if (backendProcess.isRunning()) {
          sendStatus({
            status: "error",
            message: "Backend did not respond after 60 seconds.",
          });
        }
      } catch (error) {
        dialog.showErrorBox("Backend Startup Failed", String(error));
        app.quit();
      }
    });
  }

  app.on("window-all-closed", () => {
    // tray keeps the app alive
  });

  app.on("before-quit", () => {
    isQuitting = true;
    backend?.kill();
  });

  process.on("exit", () => {
    backend?.kill();
  });

  process.on("SIGINT", () => {
    isQuitting = true;
    backend?.kill();
    process.exit(0);
  });

  process.on("SIGTERM", () => {
    isQuitting = true;
    backend?.kill();
    process.exit(0);
  });

  return { appSender, getWindow };
}
