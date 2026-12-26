import fs from "fs";
import os from "os";
import path from "path";
import { afterEach, describe, expect, test, vi } from "vitest";
import {
  exitMessage,
  startupErrorPath,
  waitForBackend,
  waitForRuntimePort,
  type BackendStatus,
} from "./backendProcess.ts";

const url = "http://localhost:1/actuator/health";

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("waitForBackend", () => {
  test("gives up at once when the backend is not running", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const statuses: BackendStatus[] = [];

    const ok = await waitForBackend(url, {}, (s) => statuses.push(s), () => false, 5, 1);

    expect(ok).toBe(false);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(statuses).toEqual([]);
  });

  test("returns true when the backend answers", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({}));

    const ok = await waitForBackend(url, {}, () => {}, () => true, 5, 1);

    expect(ok).toBe(true);
  });

  test("does not report starting after the backend exited during a try", async () => {
    let running = true;
    const fetchMock = vi.fn().mockImplementation(async () => {
      running = false;
      throw new Error("refused");
    });
    vi.stubGlobal("fetch", fetchMock);
    const statuses: BackendStatus[] = [];

    const ok = await waitForBackend(url, {}, (s) => statuses.push(s), () => running, 5, 1);

    expect(ok).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(statuses).toEqual([]);
  });

  test("keeps reporting starting while the backend runs and stays silent", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("refused")));
    const statuses: BackendStatus[] = [];

    const ok = await waitForBackend(url, {}, (s) => statuses.push(s), () => true, 3, 1);

    expect(ok).toBe(false);
    expect(statuses.map((s) => s.attempt)).toEqual([1, 2, 3]);
  });
});

describe("waitForRuntimePort", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "beamlink-port-"));
  const file = path.join(dir, "peer-runtime.json");

  afterEach(() => {
    fs.rmSync(file, { force: true });
  });

  test("waits past a half written file and returns the port", async () => {
    fs.writeFileSync(file, '{"port":');
    setTimeout(() => fs.writeFileSync(file, '{"port":51234}'), 20);

    const port = await waitForRuntimePort(file, () => true, 100, 5);

    expect(port).toBe(51234);
  });

  test("returns null when the file never appears", async () => {
    expect(await waitForRuntimePort(file, () => true, 3, 1)).toBeNull();
  });

  test("returns null when the backend is not running", async () => {
    fs.writeFileSync(file, '{"port":51234}');

    expect(await waitForRuntimePort(file, () => false, 3, 1)).toBeNull();
  });
});

describe("exitMessage", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "beamlink-exit-"));

  afterEach(() => {
    fs.rmSync(startupErrorPath(dir), { force: true });
  });

  test("returns the reason the backend wrote", async () => {
    fs.writeFileSync(startupErrorPath(dir), "TLS port 9091 is already in use.");

    expect(await exitMessage(dir, 1)).toBe("TLS port 9091 is already in use.");
  });

  test("returns the exit code when there is no reason file", async () => {
    expect(await exitMessage(dir, 1)).toBe("Backend stopped unexpectedly (code 1).");
  });
});
