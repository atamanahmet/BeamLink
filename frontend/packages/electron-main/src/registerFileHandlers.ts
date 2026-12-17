import fs from "fs";
import os from "os";
import path from "path";
import {
  rejectNonAppSender,
  type AppSenderGuardOptions,
} from "./appSender.ts";
import type { FsEntryResult, FsResult, FsRootResult } from "./fsIpcTypes.ts";
import { isAbsolutePathArg } from "./pathArg.ts";

type InvokeEvent = {
  senderFrame?: { url: string } | null;
  sender?: { mainFrame?: unknown } | null;
};

type IpcMainLike = {
  handle: (
    channel: string,
    listener: (event: InvokeEvent, ...args: unknown[]) => unknown,
  ) => void;
};

export type RegisterFileHandlersOptions = AppSenderGuardOptions;

/**
 * Maps a node fs error to a short code string.
 */
function fsErrorCode(error: unknown): string {
  const code =
    error && typeof error === "object" && "code" in error
      ? String((error as { code: unknown }).code)
      : "";
  if (code === "EEXIST") return "EXISTS";
  if (code === "ENOENT") return "NOT_FOUND";
  if (code === "EACCES" || code === "EPERM") return "PERMISSION";
  return "IO_ERROR";
}

/**
 * Returns the drive letters that can be reached.
 */
async function windowsRoots(): Promise<FsRootResult[]> {
  const roots = await Promise.all(
    [..."ABCDEFGHIJKLMNOPQRSTUVWXYZ"].map(async (letter) => {
      const fullPath = `${letter}:\\`;
      try {
        await fs.promises.access(fullPath);
      } catch {
        return null;
      }
      return {
        name: `${letter}:`,
        fullPath,
        isDirectory: true as const,
        locked: false,
        hidden: false,
      };
    }),
  );
  return roots.filter((root) => root !== null);
}

/**
 * Reads the size and access state of one folder entry.
 */
async function describeEntry(
  dirPath: string,
  entry: fs.Dirent,
): Promise<FsEntryResult> {
  const fullPath = path.join(dirPath, entry.name);
  const isDirectory = entry.isSymbolicLink()
    ? await fs.promises.stat(fullPath).then(
        (stats) => stats.isDirectory(),
        () => false,
      )
    : entry.isDirectory();
  const hidden = entry.name.startsWith(".");

  let locked = false;
  try {
    await fs.promises.access(fullPath, fs.constants.R_OK);
  } catch {
    locked = true;
  }

  let size: number | undefined;
  if (!isDirectory && !locked) {
    try {
      size = (await fs.promises.stat(fullPath)).size;
    } catch {
      locked = true;
    }
  }

  return { name: entry.name, fullPath, isDirectory, size, locked, hidden };
}

/**
 * Registers shared file browser IPC handlers on ipcMain.
 */
export function registerFileHandlers(
  ipcMain: IpcMainLike,
  options: RegisterFileHandlersOptions,
): void {
  ipcMain.handle("fs:get-homedir", (event) => {
    const bad = rejectNonAppSender(event, options);
    if (bad) return bad;
    return { ok: true, data: os.homedir() } satisfies FsResult<string>;
  });

  ipcMain.handle("fs:get-roots", async (event) => {
    const bad = rejectNonAppSender(event, options);
    if (bad) return bad;

    if (process.platform === "win32") {
      return {
        ok: true,
        data: await windowsRoots(),
      } satisfies FsResult<FsRootResult[]>;
    }

    return {
      ok: true,
      data: [
        {
          name: "/",
          fullPath: "/",
          isDirectory: true,
          locked: false,
          hidden: false,
        },
      ],
    } satisfies FsResult<FsRootResult[]>;
  });

  ipcMain.handle("fs:read-dir", async (event, dirPath) => {
    const bad = rejectNonAppSender(event, options);
    if (bad) return bad;
    if (!isAbsolutePathArg(dirPath)) {
      return { ok: false, code: "INVALID_PATH" } satisfies FsResult<never>;
    }

    try {
      const raw = await fs.promises.readdir(dirPath, { withFileTypes: true });
      const entries = await Promise.all(
        raw.map((entry) => describeEntry(dirPath, entry)),
      );
      return { ok: true, data: entries } satisfies FsResult<FsEntryResult[]>;
    } catch (error) {
      return { ok: false, code: fsErrorCode(error) } satisfies FsResult<never>;
    }
  });

  ipcMain.handle("fs:mkdir", async (event, dirPath) => {
    const bad = rejectNonAppSender(event, options);
    if (bad) return bad;
    if (!isAbsolutePathArg(dirPath)) {
      return { ok: false, code: "INVALID_PATH" } satisfies FsResult<never>;
    }

    try {
      await fs.promises.mkdir(dirPath, { recursive: false });
      return { ok: true, data: null } satisfies FsResult<null>;
    } catch (error) {
      return { ok: false, code: fsErrorCode(error) } satisfies FsResult<never>;
    }
  });

  ipcMain.handle("fs:exists", async (event, dirPath) => {
    const bad = rejectNonAppSender(event, options);
    if (bad) return bad;
    if (!isAbsolutePathArg(dirPath)) {
      return { ok: false, code: "INVALID_PATH" } satisfies FsResult<never>;
    }
    const found = await fs.promises.access(dirPath).then(
      () => true,
      () => false,
    );
    return { ok: true, data: found } satisfies FsResult<boolean>;
  });
}
