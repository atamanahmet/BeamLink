import fs from "fs";
import os from "os";
import path from "path";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { fakeIpcMain, testAppSender } from "./ipcTestKit.ts";
import { registerFileHandlers } from "./registerFileHandlers.ts";

const ipc = fakeIpcMain();
registerFileHandlers(ipc, testAppSender);

let dir = "";

beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), "beamlink-fs-"));
});

afterEach(() => {
  fs.rmSync(dir, { recursive: true, force: true });
});

describe("file handlers", () => {
  test("lists folders and file sizes", async () => {
    fs.mkdirSync(path.join(dir, "sub"));
    fs.writeFileSync(path.join(dir, ".note"), "abc");

    const result = (await ipc.invoke("fs:read-dir", dir)) as {
      data: { name: string; isDirectory: boolean; size?: number; hidden: boolean }[];
    };
    const byName = new Map(result.data.map((entry) => [entry.name, entry]));

    expect(byName.get("sub")).toMatchObject({ isDirectory: true });
    expect(byName.get(".note")).toMatchObject({
      isDirectory: false,
      size: 3,
      hidden: true,
    });
  });

  test("lists a linked folder as a folder", async () => {
    const real = path.join(dir, "real");
    fs.mkdirSync(real);
    fs.symlinkSync(real, path.join(dir, "link"), "junction");

    const result = (await ipc.invoke("fs:read-dir", dir)) as {
      data: { name: string; isDirectory: boolean; locked: boolean }[];
    };
    const link = result.data.find((entry) => entry.name === "link");

    expect(link).toMatchObject({ isDirectory: true, locked: false });
  });

  test("lists a link to a missing folder as locked, not a folder", async () => {
    const real = path.join(dir, "gone");
    fs.mkdirSync(real);
    fs.symlinkSync(real, path.join(dir, "broken"), "junction");
    fs.rmdirSync(real);

    const result = (await ipc.invoke("fs:read-dir", dir)) as {
      data: { name: string; isDirectory: boolean; locked: boolean }[];
    };
    const broken = result.data.find((entry) => entry.name === "broken");

    expect(broken).toMatchObject({ isDirectory: false, locked: true });
  });

  test("creates a folder once and reports it", async () => {
    const target = path.join(dir, "made");

    expect(await ipc.invoke("fs:exists", target)).toEqual({ ok: true, data: false });
    expect(await ipc.invoke("fs:mkdir", target)).toEqual({ ok: true, data: null });
    expect(await ipc.invoke("fs:exists", target)).toEqual({ ok: true, data: true });
    expect(await ipc.invoke("fs:mkdir", target)).toEqual({
      ok: false,
      code: "EXISTS",
    });
  });

  test("rejects relative paths and non strings", async () => {
    for (const channel of ["fs:read-dir", "fs:mkdir", "fs:exists"]) {
      for (const bad of ["relative/path", 7, undefined]) {
        expect(await ipc.invoke(channel, bad)).toEqual({
          ok: false,
          code: "INVALID_PATH",
        });
      }
    }
  });

  test("rejects a foreign page before touching disk", async () => {
    const target = path.join(dir, "evil");

    expect(
      await ipc.invokeFrom("https://evil.example/", "fs:mkdir", target),
    ).toEqual({ ok: false, code: "INVALID_SENDER" });
    expect(fs.existsSync(target)).toBe(false);
  });
});
