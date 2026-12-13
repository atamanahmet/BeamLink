import type { IncomingRequestApi, ReceiveConfirmationApi } from "@beamlink/core";
import { Beamlink } from "../native/beamlinkPlugin.ts";

/**
 * Sends that wait for the user, read from the native receiver.
 */
export const incomingRequestApi: IncomingRequestApi = {
  getIncoming: async () => (await Beamlink.getIncoming()).requests,

  watchIncoming: (onChange) => {
    let stopped = false;
    let remove: (() => Promise<void>) | undefined;
    void Beamlink.addListener("incomingChanged", onChange).then((handle) => {
      if (stopped) {
        void handle.remove();
        return;
      }
      remove = handle.remove;
      onChange();
    });
    return () => {
      stopped = true;
      void remove?.();
    };
  },
};

/**
 * The phone setting that holds incoming files until the user accepts.
 */
export const receiveConfirmationApi: ReceiveConfirmationApi = {
  getReceiveConfirmation: () => Beamlink.getReceiveConfirmation(),
  putReceiveConfirmation: (required) =>
    Beamlink.putReceiveConfirmation({ required }),
};
