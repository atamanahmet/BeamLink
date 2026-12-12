import { describe, expect, test } from "vitest";
import { raiseWindow, type RaisableWindow } from "./raiseWindow.ts";

/**
 * Records every call so the order can be checked.
 */
function fakeWindow(minimized: boolean): {
  win: RaisableWindow;
  calls: string[];
} {
  const calls: string[] = [];
  const win: RaisableWindow = {
    isMinimized: () => minimized,
    restore: () => calls.push("restore"),
    showInactive: () => calls.push("showInactive"),
    setAlwaysOnTop: (flag) => calls.push(`top:${flag}`),
    moveTop: () => calls.push("moveTop"),
    flashFrame: (flag) => calls.push(`flash:${flag}`),
  };
  return { win, calls };
}

describe("raiseWindow", () => {
  test("raises a hidden window above others and leaves it a normal window", () => {
    const { win, calls } = fakeWindow(false);
    raiseWindow(win);
    expect(calls).toEqual([
      "showInactive",
      "top:true",
      "moveTop",
      "top:false",
      "flash:true",
    ]);
  });

  test("restores a minimized window first", () => {
    const { win, calls } = fakeWindow(true);
    raiseWindow(win);
    expect(calls[0]).toBe("restore");
  });
});
