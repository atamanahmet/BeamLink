import type { ElectronApi } from "./electronApi.ts";

declare global {
  interface Window {
    electronAPI: ElectronApi;
  }
}
