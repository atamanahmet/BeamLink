import { app, BrowserWindow, type IpcMain } from "electron";
import fs from "fs";
import path from "path";
import {
  isExactAppSenderUrl,
  rejectNonAppSender,
  type AppSenderGuardOptions,
} from "./appSender.ts";
import { raiseWindow } from "./raiseWindow.ts";
import {
  isHexColor,
  readSavedWindowTheme,
  saveWindowTheme,
} from "./windowTheme.ts";

const DEFAULT_WINDOW_THEME = {
  background: "#121212",
  foreground: "#f5f5f5",
};

export type AppWindowOptions = {
  mainDir: string;
  devOrigin: string;
  appSender: AppSenderGuardOptions;
  isQuitting: () => boolean;
  onSessionEnd: () => void;
};

/**
 * Returns the window and tray icon path for this platform.
 */
export function appIconPath(mainDir: string): string {
  const base = path.join(mainDir, "../assets");

  if (process.platform === "win32") {
    const ico = path.join(base, "icon.ico");
    return fs.existsSync(ico) ? ico : path.join(base, "icon.png");
  }

  if (process.platform === "darwin") {
    const icns = path.join(base, "icon.icns");
    return fs.existsSync(icns) ? icns : path.join(base, "icon.png");
  }

  return path.join(base, "icon.png");
}

/**
 * Returns the path of the saved window theme file.
 */
function windowThemePath(): string {
  return path.join(app.getPath("userData"), "window-theme.json");
}

/**
 * Creates the hidden main window and loads the app page.
 */
export function createAppWindow(options: AppWindowOptions): BrowserWindow {
  const theme = readSavedWindowTheme(windowThemePath(), DEFAULT_WINDOW_THEME);
  const window = new BrowserWindow({
    show: false,
    width: 1280,
    height: 800,
    minWidth: 900,
    minHeight: 600,
    icon: appIconPath(options.mainDir),
    backgroundColor: theme.background,
    titleBarStyle: "hidden",
    titleBarOverlay: {
      color: theme.background,
      symbolColor: theme.foreground,
      height: 40,
    },
    webPreferences: {
      preload: path.join(options.mainDir, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  window.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
  window.webContents.on("will-navigate", (event, url) => {
    if (!isExactAppSenderUrl({ ...options.appSender, senderUrl: url })) {
      event.preventDefault();
    }
  });

  if (process.env.NODE_ENV === "development") {
    window.loadURL(options.devOrigin);
  } else {
    window.loadFile(path.join(options.mainDir, "../dist/index.html"));
  }
  window.on("close", (e) => {
    if (!options.isQuitting()) {
      e.preventDefault();
      window.hide();
      if (process.platform === "darwin") app.dock?.hide();
    }
  });
  window.on("session-end", () => {
    options.onSessionEnd();
  });
  return window;
}

/**
 * Registers the window theme, show and alert IPC handlers.
 */
export function registerWindowHandlers(
  ipcMain: IpcMain,
  appSender: AppSenderGuardOptions,
  getWindow: () => BrowserWindow | null,
): void {
  ipcMain.handle(
    "window:set-theme",
    async (
      event,
      colors: { background?: unknown; foreground?: unknown },
    ) => {
      const bad = rejectNonAppSender(event, appSender);
      if (bad) return bad;
      if (
        typeof colors?.background !== "string" ||
        typeof colors?.foreground !== "string" ||
        !isHexColor(colors.background) ||
        !isHexColor(colors.foreground)
      ) {
        return { ok: false, code: "INVALID_THEME" };
      }
      const win = BrowserWindow.fromWebContents(event.sender);
      if (!win) {
        return { ok: false, code: "INVALID_SENDER" };
      }
      const next = {
        background: colors.background,
        foreground: colors.foreground,
      };
      win.setBackgroundColor(next.background);
      if (typeof win.setTitleBarOverlay === "function") {
        try {
          win.setTitleBarOverlay({
            color: next.background,
            symbolColor: next.foreground,
            height: 40,
          });
        } catch (error) {
          console.error("[theme] setTitleBarOverlay failed:", error);
        }
      }
      saveWindowTheme(windowThemePath(), next);
    },
  );

  ipcMain.handle("window:show", async (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    const win = BrowserWindow.fromWebContents(event.sender) ?? getWindow();
    if (!win) {
      return { ok: false, code: "INVALID_SENDER" };
    }
    win.show();
    win.focus();
    if (process.platform === "darwin") app.dock?.show();
    return { ok: true };
  });

  ipcMain.handle("window:alert", async (event) => {
    const bad = rejectNonAppSender(event, appSender);
    if (bad) return bad;
    const win = BrowserWindow.fromWebContents(event.sender) ?? getWindow();
    if (!win) {
      return { ok: false, code: "INVALID_SENDER" };
    }
    raiseWindow(win);
    if (process.platform === "darwin") app.dock?.show();
    return { ok: true };
  });
}
