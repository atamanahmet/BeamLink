import type { SettingsApi } from "@beamlink/core";

const FIRST_RUN_KEY = "beamlink.firstRunCompleted";

/**
 * Settings stubs. Nexus address lives in NexusSettingsSection + native prefs.
 */
export const settingsApi: SettingsApi = {
  getUploadDir: async () => ({ path: "" }),

  putUploadDir: async () => ({ path: "" }),

  getSpeedCap: async () => ({ value: 0 }),

  putSpeedCap: async () => {},

  getTotalSpeedLimit: async () => ({ value: null }),

  putTotalSpeedLimit: async () => {},

  getResumePolicy: async () => ({ resumePolicy: "OWNER_ONLY" as const }),

  putResumePolicy: async () => {},

  getMinFreeSpace: async () => ({ value: 1073741824 }),

  putMinFreeSpace: async () => {},

  getFirstRunCompleted: async () => ({
    value: localStorage.getItem(FIRST_RUN_KEY) === "true",
  }),

  putFirstRunCompleted: async (value) => {
    localStorage.setItem(FIRST_RUN_KEY, String(value));
  },

  openUploadsFolder: async () => {},

  openLogs: async () => {},

  changeCredentials: async () => {
    throw new Error("Credentials are not used on Android");
  },
};
