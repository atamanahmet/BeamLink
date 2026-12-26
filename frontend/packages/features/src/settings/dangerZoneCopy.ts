export type ConfirmKind = "reRegister" | "network" | "factory";

export type ResetTargetKind = "device" | "nexus";

const DEVICE_REREGISTER_DELETED = [
  "This device identity, tokens, nonce, nexus public key, and peer cache",
  "Best-effort remove of this device on nexus",
];
const DEVICE_REREGISTER_KEPT = [
  "Uploaded and received files",
  "Transfers, logs, settings, and the nexus URL",
];
const DEVICE_FACTORY_DELETED = [
  "All database rows",
  "In-memory state",
  "Temp directory contents",
  "Remove the old entry on the nexus.",
];
const DEVICE_FACTORY_KEPT = [
  "Schema and Flyway history",
  "Uploaded and received files",
];
const NEXUS_NETWORK_DELETED = [
  "Devices, transfers, and logs",
  "WebSocket sessions, caches, and nonces",
];
const NEXUS_NETWORK_KEPT = [
  "Admin account and JWT keys",
  "Database file and Flyway history",
];
const NEXUS_FACTORY_DELETED = [
  "Devices, transfers, and logs",
  "WebSocket sessions, caches, and nonces",
  "Admin account. All admin sessions die",
];
const NEXUS_FACTORY_KEPT = ["JWT keys, database file, and Flyway history"];

/**
 * Title and lists shown before a reset is confirmed.
 */
export function dangerZoneCopy(
  confirmKind: ConfirmKind | null,
  kind: ResetTargetKind,
) {
  if (confirmKind === "reRegister") {
    return {
      title: "Wipe identity and connect again",
      deleted: DEVICE_REREGISTER_DELETED,
      kept: DEVICE_REREGISTER_KEPT,
    };
  }
  if (confirmKind === "network") {
    return {
      title: "Reset network data",
      deleted: NEXUS_NETWORK_DELETED,
      kept: NEXUS_NETWORK_KEPT,
    };
  }
  if (kind === "device") {
    return {
      title: "Factory reset",
      deleted: DEVICE_FACTORY_DELETED,
      kept: DEVICE_FACTORY_KEPT,
    };
  }
  return {
    title: "Factory reset",
    deleted: NEXUS_FACTORY_DELETED,
    kept: NEXUS_FACTORY_KEPT,
  };
}
