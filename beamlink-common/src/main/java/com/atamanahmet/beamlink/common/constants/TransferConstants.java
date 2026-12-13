package com.atamanahmet.beamlink.common.constants;

public final class TransferConstants {

    private TransferConstants() {}

    public static final long RETRY_DELAY_MS = 2000L;
    public static final long PAUSE_HOLD_POLL_MS = 500L;
    public static final long CHUNK_TIMEOUT_SECONDS = 30L;
    public static final String CHUNK_SHA256_HEADER = "X-Chunk-SHA256";
    public static final long NOTIFY_TIMEOUT_SECONDS = 5L;
    public static final long REQUEST_TIMEOUT_SECONDS = 30L;
    public static final long REGISTER_TIMEOUT_SECONDS = 120L;
    public static final long STALL_TIMEOUT_SECONDS = 60L;
    public static final String STALL_REASON = "STALLED";
    public static final long STALL_RETRY_INTERVAL_MS = 30_000L;
    public static final long STALL_RETRY_WINDOW_SECONDS = 600L;
}