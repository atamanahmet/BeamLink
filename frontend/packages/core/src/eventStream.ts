const RETRY_MS = 3000;

/**
 * Reads a server event stream with fetch, so a request can carry headers.
 * Calls onChange on each connect and on each matching event, and reconnects
 * until stopped.
 */
export function watchEventStream(
  open: (signal: AbortSignal) => Promise<Response>,
  eventName: string,
  onChange: () => void,
  retryMs: number = RETRY_MS,
): () => void {
  const abort = new AbortController();

  const run = async () => {
    while (!abort.signal.aborted) {
      try {
        const response = await open(abort.signal);
        if (response.ok && response.body) {
          onChange();
          await readEvents(response.body, `event:${eventName}`, onChange);
        }
      } catch {
        await Promise.resolve();
      }
      if (abort.signal.aborted) return;
      await new Promise((resolve) => setTimeout(resolve, retryMs));
    }
  };

  void run();
  return () => abort.abort();
}

/**
 * Reads lines until the stream ends. A line can be split across chunks.
 */
async function readEvents(
  body: ReadableStream<Uint8Array>,
  eventLine: string,
  onChange: () => void,
) {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let pending = "";
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return;
    pending += decoder.decode(value, { stream: true });
    const lines = pending.split("\n");
    pending = lines.pop() ?? "";
    for (const line of lines) {
      if (line.replace("\r", "").replace("event: ", "event:") === eventLine) {
        onChange();
      }
    }
  }
}
