import axios from "axios";
import { useAuthStore } from "../store/authStore";

export const apiClient = axios.create({
  timeout: 10000,
  withCredentials: false,
});

export const healthClient = axios.create({
  timeout: 5000,
});

apiClient.interceptors.request.use((config) => {
  const token = useAuthStore.getState().token;
  if (token) {
    config.headers.set("X-Auth-Token", token);
  }
  return config;
});

apiClient.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status;
    const url = String(error.config?.url ?? "");
    if (
      status === 401 &&
      !url.includes("/auth/login") &&
      !url.includes("/auth/setup") &&
      !url.includes("/auth/status") &&
      !url.includes("/auth/reset-password") &&
      !url.includes("/auth/erase")
    ) {
      useAuthStore.getState().clearSession();
      void window.electronAPI?.clearAuthToken?.();
    }
    return Promise.reject(error);
  },
);

/**
 * Points clients at the running backend.
 */
export function setApiBaseUrl(backendUrl: string) {
  apiClient.defaults.baseURL = `${backendUrl}/api/nexus`;
  healthClient.defaults.baseURL = backendUrl;
}
