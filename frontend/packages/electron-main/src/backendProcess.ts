import { spawn, type ChildProcess } from "child_process";
import fs from "fs";
import path from "path";

export type BackendStatus = {
  status: string;
  backendUrl?: string;
  message?: string;
  attempt?: number;
  max?: number;
};

export type BackendProcessOptions = {
  jreDir: string;
  jarPath: string;
  workingDir: string;
  runtimeDir: string;
  env: NodeJS.ProcessEnv;
  onStatus: (status: BackendStatus) => void;
  isQuitting: () => boolean;
};

/**
 * Returns the path of the file where the backend writes why it could not start.
 */
export function startupErrorPath(runtimeDir: string): string {
  return path.join(runtimeDir, "startup-error.txt");
}

/**
 * Returns the reason the backend wrote, or the exit code when there is none.
 */
export async function exitMessage(
  runtimeDir: string,
  code: number | null,
): Promise<string> {
  try {
    return await fs.promises.readFile(startupErrorPath(runtimeDir), "utf-8");
  } catch {
    return `Backend stopped unexpectedly (code ${code}).`;
  }
}

/**
 * Creates the handle that starts and stops the bundled Java backend.
 */
export function createBackendProcess(options: BackendProcessOptions) {
  let child: ChildProcess | null = null;
  let running = false;

  function start(): void {
    const javaBinary = process.platform === "win32" ? "java.exe" : "java";
    const javaPath = path.join(options.jreDir, "bin", javaBinary);

    if (!fs.existsSync(javaPath)) {
      console.error("[backend] Java not found at:", javaPath);
      options.onStatus({
        status: "error",
        message: `Java not found at: ${javaPath}`,
      });
      return;
    }

    if (!fs.existsSync(options.jarPath)) {
      console.error("[backend] JAR not found at:", options.jarPath);
      options.onStatus({
        status: "error",
        message: `JAR not found at: ${options.jarPath}`,
      });
      return;
    }

    child = spawn(
      javaPath,
      [
        `-Dbeamlink.runtime.dir=${options.runtimeDir}`,
        "-Dbeamlink.exit-on-stdin-close=true",
        "-jar",
        options.jarPath,
      ],
      {
        cwd: options.workingDir,
        stdio: ["pipe", "pipe", "pipe"],
        env: options.env,
      },
    );
    running = true;

    child.stdout?.on("data", (d) =>
      console.log("[backend]", d.toString().trimEnd()),
    );
    child.stderr?.on("data", (d) =>
      console.error("[backend]", d.toString().trimEnd()),
    );
    child.on("exit", async (code) => {
      console.log(`[backend] exited with code ${code}`);
      running = false;
      if (!options.isQuitting()) {
        options.onStatus({
          status: "error",
          message: await exitMessage(options.runtimeDir, code),
        });
      }
    });
  }

  function kill(): void {
    if (child && !child.killed) {
      child.kill();
      child = null;
    }
  }

  function isRunning(): boolean {
    return running;
  }

  return { start, kill, isRunning };
}

/**
 * Reads the port from the runtime file, or null when it is missing or incomplete.
 */
async function readRuntimePort(runtimePath: string): Promise<number | null> {
  try {
    const raw = await fs.promises.readFile(runtimePath, "utf-8");
    const port: unknown = JSON.parse(raw).port;
    return typeof port === "number" ? port : null;
  } catch {
    return null;
  }
}

/**
 * Waits for the backend to write its port.
 * Returns null when the process stops or all retries are used.
 */
export async function waitForRuntimePort(
  runtimePath: string,
  isRunning: () => boolean,
  retries = 120,
  intervalMs = 500,
): Promise<number | null> {
  for (let i = 0; i < retries && isRunning(); i++) {
    const port = await readRuntimePort(runtimePath);
    if (port !== null) {
      return port;
    }
    await new Promise((res) => setTimeout(res, intervalMs));
  }
  return null;
}

/**
 * Polls the backend until it answers, or gives up after all retries.
 * Stops at once when the backend process is no longer running.
 */
export async function waitForBackend(
  url: string,
  headers: Record<string, string>,
  onStatus: (status: BackendStatus) => void,
  isRunning: () => boolean,
  retries = 60,
  intervalMs = 1000,
): Promise<boolean> {
  for (let i = 0; i < retries; i++) {
    if (!isRunning()) {
      return false;
    }
    try {
      await fetch(url, { headers });
      return true;
    } catch {
      if (!isRunning()) {
        return false;
      }
      onStatus({ status: "starting", attempt: i + 1, max: retries });
      await new Promise((res) => setTimeout(res, intervalMs));
    }
  }
  return false;
}
