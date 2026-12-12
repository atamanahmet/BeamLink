import { useEffect, useRef } from "react";
import type { IncomingRequest } from "@beamlink/core";
import { incomingToastCopy, unseenRequests } from "./incomingAlert.ts";

type AlertWindowApi = { electronAPI?: { alertWindow?: () => Promise<unknown> } };

/**
 * Shows one toast per new request and raises the window. Requests already waiting at start are skipped.
 */
export function useIncomingAlert(
  requests: IncomingRequest[],
  senderName: (deviceId: string) => string,
  ready: boolean,
) {
  const seen = useRef<Set<string> | null>(null);
  const notes = useRef(new Map<string, Notification>());

  useEffect(() => {
    if (!ready) {
      return;
    }
    const known = seen.current;
    seen.current = new Set(requests.map((request) => request.id));
    for (const [id, note] of [...notes.current]) {
      if (!seen.current.has(id)) {
        note.close();
        notes.current.delete(id);
      }
    }
    if (known === null) {
      return;
    }
    const fresh = unseenRequests(known, requests);
    if (fresh.length === 0) {
      return;
    }
    void (window as unknown as AlertWindowApi).electronAPI?.alertWindow?.();
    for (const request of fresh) {
      void showToast(request, senderName(request.sourceDeviceId), notes.current);
    }
  }, [requests, senderName, ready]);
}

/**
 * Asks permission once, then shows a tagged Notification.
 */
async function showToast(
  request: IncomingRequest,
  sender: string,
  notes: Map<string, Notification>,
) {
  if (typeof Notification === "undefined") {
    return;
  }
  if (Notification.permission === "default") {
    await Notification.requestPermission();
  }
  if (Notification.permission !== "granted") {
    return;
  }
  const copy = incomingToastCopy(request, sender);
  const note = new Notification(copy.title, { body: copy.body, tag: request.id });
  note.onclick = () => {
    void (window as unknown as AlertWindowApi).electronAPI?.alertWindow?.();
    note.close();
  };
  notes.set(request.id, note);
}
