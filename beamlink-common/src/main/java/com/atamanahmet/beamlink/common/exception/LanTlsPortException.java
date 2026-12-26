package com.atamanahmet.beamlink.common.exception;

/**
 * No usable LAN TLS port. The message is shown to the user.
 */
public class LanTlsPortException extends RuntimeException {

    public LanTlsPortException(String message) {
        super(message);
    }
}
