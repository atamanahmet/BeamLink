import { useState } from "react";

const STORAGE_KEY = "lastSelectedPeer";

/**
 * Peer chosen in the send screen, kept across restarts.
 */
export function useLastSelectedPeer() {
  const [selectedPeer, setSelectedPeer] = useState(
    () => localStorage.getItem(STORAGE_KEY) ?? "",
  );

  const selectPeer = (deviceId: string) => {
    localStorage.setItem(STORAGE_KEY, deviceId);
    setSelectedPeer(deviceId);
  };

  return [selectedPeer, selectPeer] as const;
}
