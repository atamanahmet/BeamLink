import { describe, expect, it, vi } from "vitest";
import {
  loadTransferExpiryAction,
  saveTransferExpiryAction,
} from "./transferExpiryActions.ts";
import type { TransferExpiryState } from "./types.ts";

const EMPTY: TransferExpiryState = { value: null, save: "idle", error: null };

function store() {
  let state = EMPTY;
  return {
    get: () => state,
    set: (updater: (prev: TransferExpiryState) => TransferExpiryState) => {
      state = updater(state);
    },
  };
}

describe("transfer expiry actions", () => {
  it("keeps the value empty when the load fails", async () => {
    const state = store();

    await loadTransferExpiryAction(
      {
        getTransferExpiry: vi.fn().mockRejectedValue(new Error("down")),
        putTransferExpiry: vi.fn(),
      },
      state.set,
    );

    expect(state.get().value).toBeNull();
    expect(state.get().error).not.toBeNull();
  });

  it("does not save before the stored hours are loaded", async () => {
    const put = vi.fn();

    await saveTransferExpiryAction(
      { getTransferExpiry: vi.fn(), putTransferExpiry: put },
      EMPTY,
      store().set,
    );

    expect(put).not.toHaveBeenCalled();
  });

  it("sends both hours and shows the server error", async () => {
    const put = vi.fn().mockRejectedValue({
      response: {
        status: 400,
        data: { detail: "bad hours", correlationId: "c-ex" },
      },
    });
    const state = store();
    const value = { runningHours: 72, pausedHours: 168 };

    await saveTransferExpiryAction(
      { getTransferExpiry: vi.fn(), putTransferExpiry: put },
      { ...EMPTY, value },
      state.set,
    );

    expect(put).toHaveBeenCalledWith(value);
    expect(state.get().save).toBe("error");
    expect(state.get().error).toBe("bad hours");
    expect(state.get().correlationId).toBe("c-ex");
  });
});
