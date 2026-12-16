import fs from "fs";
import os from "os";
import path from "path";
import {
  buildDesktopFileText,
  desktopExecMatches,
  isDesktopAutostartEnabled,
} from "./autostartDesktop.ts";

export type AutostartOptions = {
  appId: string;
  displayName: string;
  desktopFileName: string;
};

export type AutostartStatus = {
  supported: boolean;
  enabled: boolean;
};

type ElectronAppLike = {
  isPackaged: boolean;
  setLoginItemSettings: (settings: {
    openAtLogin: boolean;
    args?: string[];
  }) => void;
  getLoginItemSettings: (options?: { args?: string[] }) => {
    openAtLogin: boolean;
  };
};

type AutostartEnv = {
  platform: NodeJS.Platform;
  appImage: string | undefined;
  homedir: () => string;
};

/**
 * Builds the Linux autostart desktop file path.
 */
function linuxDesktopPath(
  desktopFileName: string,
  homedir: () => string,
): string {
  return path.join(homedir(), ".config", "autostart", desktopFileName);
}

/**
 * Reads a text file, or returns null when it does not exist.
 */
async function readIfExists(file: string): Promise<string | null> {
  try {
    return await fs.promises.readFile(file, "utf-8");
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") {
      return null;
    }
    throw error;
  }
}

/**
 * Creates an autostart controller for one Electron app.
 */
export function createAutostart(
  app: ElectronAppLike,
  opts: AutostartOptions,
  env: AutostartEnv = {
    platform: process.platform,
    appImage: process.env.APPIMAGE,
    homedir: () => os.homedir(),
  },
) {
  /**
   * True when this platform and package layout can use autostart.
   */
  function isSupported(): boolean {
    if (!app.isPackaged) {
      return false;
    }
    if (env.platform === "win32") {
      return true;
    }
    if (env.platform === "linux") {
      return Boolean(env.appImage);
    }
    return false;
  }

  /**
   * Rewrites the Linux desktop file when Exec is stale.
   */
  async function syncLinuxDesktopExec(): Promise<void> {
    if (!isSupported() || env.platform !== "linux" || !env.appImage) {
      return;
    }
    const file = linuxDesktopPath(opts.desktopFileName, env.homedir);
    const content = await readIfExists(file);
    if (content === null || !isDesktopAutostartEnabled(content)) {
      return;
    }
    if (desktopExecMatches(content, env.appImage)) {
      return;
    }
    await fs.promises.writeFile(
      file,
      buildDesktopFileText({
        name: opts.displayName,
        appImagePath: env.appImage,
      }),
      "utf-8",
    );
  }

  /**
   * Reads whether autostart is supported and enabled.
   */
  async function getAutostart(): Promise<AutostartStatus> {
    if (!isSupported()) {
      return { supported: false, enabled: false };
    }
    if (env.platform === "win32") {
      const settings = app.getLoginItemSettings({ args: ["--hidden"] });
      return { supported: true, enabled: settings.openAtLogin };
    }
    const file = linuxDesktopPath(opts.desktopFileName, env.homedir);
    const content = await readIfExists(file);
    return {
      supported: true,
      enabled: content !== null && isDesktopAutostartEnabled(content),
    };
  }

  /**
   * Enables or disables autostart for this app.
   */
  async function setAutostart(enabled: boolean): Promise<AutostartStatus> {
    if (!isSupported()) {
      return { supported: false, enabled: false };
    }
    if (env.platform === "win32") {
      app.setLoginItemSettings({
        openAtLogin: enabled,
        args: ["--hidden"],
      });
      return getAutostart();
    }
    const file = linuxDesktopPath(opts.desktopFileName, env.homedir);
    if (!enabled) {
      await fs.promises.rm(file, { force: true });
      return { supported: true, enabled: false };
    }
    if (!env.appImage) {
      return { supported: false, enabled: false };
    }
    await fs.promises.mkdir(path.dirname(file), { recursive: true });
    await fs.promises.writeFile(
      file,
      buildDesktopFileText({
        name: opts.displayName,
        appImagePath: env.appImage,
      }),
      "utf-8",
    );
    return { supported: true, enabled: true };
  }

  return {
    getAutostart,
    setAutostart,
    syncLinuxDesktopExec,
  };
}
