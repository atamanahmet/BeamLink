package com.beamlink.peer.register

/**
 * Nexus address and TLS pin actions of the settings screen.
 */
class NexusPinController(private val registration: RegistrationCoordinator) {

    data class Probe(val url: String, val fingerprint: String)

    data class Status(val url: String, val pinSet: Boolean, val pendingFingerprint: String)

    fun address(): String = registration.getNexusAddress()

    fun setAddress(url: String) = registration.setNexusAddress(url)

    /**
     * Handshake-only probe. Does not store the pin.
     */
    fun probe(url: String): Probe {
        val fingerprint = registration.probe(url)
        return Probe(url = registration.getNexusAddress(), fingerprint = fingerprint)
    }

    fun confirm(url: String, fingerprint: String) = registration.confirm(url, fingerprint)

    fun clear() = registration.clearPin()

    fun status(): Status {
        return Status(
            url = registration.getNexusAddress(),
            pinSet = registration.hasPin(),
            pendingFingerprint = registration.pendingFingerprint(),
        )
    }
}
