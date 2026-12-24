/**
 * Formats a device LAN address as ip with tls port, or ip alone when no tls port is listed.
 */
export function formatDeviceAddress(
  ip: string,
  tlsPort?: number | null,
): string {
  return tlsPort ? `${ip}:${tlsPort}` : ip;
}
