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
    child.on("exit", (code) => {
      console.log(`[backend] exited with code ${code}`);
      running = false;
      if (!options.isQuitting()) {
        options.onStatus({
          status: "error",
          message: `Backend stopped unexpectedly (code ${code}).`,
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
 * Reads the backend port from the runtime file, or returns the default.
 */
function readRuntimePort(runtimePath: string, defaultPort: number): number {
  const fileName = path.basename(runtimePath);
  try {
    const raw = fs.readFileSync(runtimePath, "utf-8");
    const parsed = JSON.parse(raw);
    const port = parseInt(parsed.port, 10);
    console.log(`[backend] port from ${fileName}: ${port}`);
    return port;
  } catch {
    console.log(
      `[backend] ${fileName} not found, using default port: ${defaultPort}`,
    );
    return defaultPort;
  }
}

/**
 * Waits for the runtime file and returns the backend port.
 */
export async function waitForRuntimePort(
  runtimePath: string,
  defaultPort: number,
  retries = 30,
  intervalMs = 500,
): Promise<number> {
  for (let i = 0; i < retries; i++) {
    if (fs.existsSync(runtimePath)) {
      return readRuntimePort(runtimePath, defaultPort);
    }
    await new Promise((res) => setTimeout(res, intervalMs));
  }
  console.log(
    `[backend] ${path.basename(runtimePath)} never appeared, using default: ${defaultPort}`,
  );
  return defaultPort;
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
