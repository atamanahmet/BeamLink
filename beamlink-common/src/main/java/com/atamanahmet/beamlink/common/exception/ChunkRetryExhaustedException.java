package com.atamanahmet.beamlink.common.exception;

/**
 * Thrown when chunk send retries are used up.
 */
public class ChunkRetryExhaustedException extends FileTransferException {

    public ChunkRetryExhaustedException(String message, Throwable cause) {
        super(message, cause);
    }
}
