import {
  watchEventStream,
  type IncomingRequest,
  type IncomingRequestApi,
  type ReceiveConfirmationApi,
} from "@beamlink/core";
import { useAuthStore } from "../store/authStore";
import { apiClient } from "./client";

/**
 * Waiting send requests and their change events.
 */
export const incomingRequestApi: IncomingRequestApi = {
  getIncoming: async () =>
    (await apiClient.get<IncomingRequest[]>("/admin/transfers/incoming")).data,

  watchIncoming: (onChange) =>
    watchEventStream(
      (signal) =>
        fetch(`${apiClient.defaults.baseURL}/admin/transfers/incoming/events`, {
          signal,
          headers: { "X-Auth-Token": useAuthStore.getState().token ?? "" },
        }),
      "incoming_changed",
      onChange,
    ),
};

/**
 * Receive confirmation setting HTTP API.
 */
export const receiveConfirmationApi: ReceiveConfirmationApi = {
  getReceiveConfirmation: async () =>
    (
      await apiClient.get<{ required: boolean }>(
        "/settings/receive-confirmation",
      )
    ).data,

  putReceiveConfirmation: async (required) => {
    await apiClient.put("/settings/receive-confirmation", { required });
  },
};
