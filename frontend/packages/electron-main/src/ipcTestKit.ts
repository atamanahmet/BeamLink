type Listener = (event: never, ...args: unknown[]) => unknown;

const APP_URL = "app://bundle/index.html";

export const testAppSender = {
  packaged: true,
  devOrigin: "http://localhost:5174",
};

/**
 * Records handlers and calls them like the renderer would.
 */
export function fakeIpcMain() {
  const handlers = new Map<string, Listener>();

  /**
   * Calls one channel from a top frame with the given URL.
   */
  async function invokeFrom(
    url: string,
    channel: string,
    ...args: unknown[]
  ): Promise<unknown> {
    const frame = { url };
    const handler = handlers.get(channel)!;
    const event = { senderFrame: frame, sender: { mainFrame: frame } };
    return handler(event as never, ...args);
  }

  return {
    handle(channel: string, listener: Listener): void {
      handlers.set(channel, listener);
    },
    invoke: (channel: string, ...args: unknown[]) =>
      invokeFrom(APP_URL, channel, ...args),
    invokeFrom,
  };
}
