import { describe, expect, it, vi } from "vitest";
import { watchEventStream } from "./eventStream.ts";

function streamOf(...chunks: string[]): Response {
  const encoder = new TextEncoder();
  return new Response(
    new ReadableStream({
      start(controller) {
        chunks.forEach((chunk) => controller.enqueue(encoder.encode(chunk)));
        controller.close();
      },
    }),
  );
}

describe("watchEventStream", () => {
  it("reports the connect and a matching event split across chunks", async () => {
    const onChange = vi.fn();
    const open = vi
      .fn()
      .mockResolvedValueOnce(
        streamOf("event:other\ndata:{}\n\nevent:incom", "ing_changed\ndata:{}\n\n"),
      )
      .mockImplementation(() => new Promise<Response>(() => {}));

    const stop = watchEventStream(open, "incoming_changed", onChange, 1);
    await vi.waitFor(() => expect(open).toHaveBeenCalledTimes(2));
    stop();

    expect(onChange).toHaveBeenCalledTimes(2);
  });

  it("retries a refused connect and reports only the successful one", async () => {
    const onChange = vi.fn();
    const open = vi
      .fn()
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockRejectedValueOnce(new Error("down"))
      .mockResolvedValueOnce(streamOf())
      .mockImplementation(() => new Promise<Response>(() => {}));

    const stop = watchEventStream(open, "incoming_changed", onChange, 1);
    await vi.waitFor(() => expect(open).toHaveBeenCalledTimes(4));
    stop();

    expect(onChange).toHaveBeenCalledTimes(1);
  });
});
