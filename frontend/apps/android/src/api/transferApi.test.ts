import { beforeEach, describe, expect, test, vi } from "vitest";
import { Beamlink } from "../native/beamlinkPlugin.ts";
import { transferApi } from "./transferApi.ts";

vi.mock("../native/beamlinkPlugin.ts", () => ({
  Beamlink: {
    resumeReceive: vi.fn(),
    resumeSend: vi.fn(),
    acceptIncoming: vi.fn(),
    cancelReceive: vi.fn(),
    cancelSend: vi.fn(),
    declineIncoming: vi.fn(),
  },
}));

beforeEach(() => {
  vi.clearAllMocks();
});

describe("phone transferApi", () => {
  test("accepting a request id does not resume a transfer", async () => {
    await transferApi.resumeTransfer("request-1", "SINGLE");
    expect(Beamlink.acceptIncoming).toHaveBeenCalledWith({ id: "request-1" });
    expect(Beamlink.resumeSend).not.toHaveBeenCalled();
    expect(Beamlink.resumeReceive).not.toHaveBeenCalled();
  });

  test("declining a request id does not cancel the running send", async () => {
    await transferApi.cancelTransfer("request-1", "SINGLE");
    expect(Beamlink.declineIncoming).toHaveBeenCalledWith({ id: "request-1" });
    expect(Beamlink.cancelSend).not.toHaveBeenCalled();
  });

  test("the send and receive cards keep their own actions", async () => {
    await transferApi.resumeTransfer("send", "SINGLE");
    await transferApi.cancelTransfer("receive", "SINGLE");
    expect(Beamlink.resumeSend).toHaveBeenCalled();
    expect(Beamlink.cancelReceive).toHaveBeenCalled();
    expect(Beamlink.acceptIncoming).not.toHaveBeenCalled();
    expect(Beamlink.declineIncoming).not.toHaveBeenCalled();
  });
});
