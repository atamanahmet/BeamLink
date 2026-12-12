export type RaisableWindow = {
  isMinimized(): boolean;
  restore(): void;
  showInactive(): void;
  setAlwaysOnTop(flag: boolean): void;
  moveTop(): void;
  flashFrame(flag: boolean): void;
};

/**
 * Shows the window above other windows without taking keyboard focus, then flashes the taskbar.
 */
export function raiseWindow(win: RaisableWindow): void {
  if (win.isMinimized()) {
    win.restore();
  }
  win.showInactive();
  win.setAlwaysOnTop(true);
  win.moveTop();
  win.setAlwaysOnTop(false);
  win.flashFrame(true);
}
