import { app, Menu, nativeImage, Tray, type BrowserWindow } from "electron";

export type AppTrayOptions = {
  iconPath: string;
  tooltip: string;
  getWindow: () => BrowserWindow | null;
  onQuit: () => void;
};

let tray: Tray | null = null;

/**
 * Creates the tray icon that shows, hides and quits the app.
 */
export function createAppTray(options: AppTrayOptions): void {
  const icon = nativeImage.createFromPath(options.iconPath);
  tray = new Tray(icon);
  tray.setToolTip(options.tooltip);
  tray.setContextMenu(
    Menu.buildFromTemplate([
      {
        label: "Open",
        click: () => {
          options.getWindow()?.show();
          options.getWindow()?.focus();
          if (process.platform === "darwin") app.dock?.show();
        },
      },
      { type: "separator" },
      {
        label: "Quit",
        click: () => {
          options.onQuit();
        },
      },
    ]),
  );
  tray.on("click", () => {
    const window = options.getWindow();
    if (window?.isVisible()) {
      window.hide();
      if (process.platform === "darwin") app.dock?.hide();
    } else {
      window?.show();
      window?.focus();
      if (process.platform === "darwin") app.dock?.show();
    }
  });
}
