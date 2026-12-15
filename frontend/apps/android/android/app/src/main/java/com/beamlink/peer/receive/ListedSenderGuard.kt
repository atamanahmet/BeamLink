package com.beamlink.peer.receive

import android.util.Log
import com.beamlink.peer.exception.ForbiddenException
import com.beamlink.peer.security.PeerJwtSubject
import java.util.UUID

/**
 * Refuses a new send from a device that is not in the nexus device list.
 * When the list cannot be read the send is refused.
 */
class ListedSenderGuard(
    private val nexusUrl: () -> String,
    private val publicToken: () -> String?,
    private val fetchPeerIds: (nexusUrl: String, publicToken: String) -> List<String>,
    private val warn: (String, Throwable) -> Unit = { message, error -> Log.w(TAG, message, error) },
) {

    /**
     * Throws ForbiddenException unless the sender is listed.
     */
    fun requireListed(senderId: UUID) {
        val url = nexusUrl()
        val token = publicToken()
        if (url.isBlank() || token.isNullOrBlank()) {
            throw ForbiddenException(CANNOT_CHECK, CODE)
        }
        val ids = try {
            fetchPeerIds(url, token)
        } catch (e: Exception) {
            warn("Device list not readable", e)
            throw ForbiddenException(CANNOT_CHECK, CODE)
        }
        if (ids.none { PeerJwtSubject.parseUuidOrNull(it) == senderId }) {
            throw ForbiddenException(NOT_LISTED, CODE)
        }
    }

    companion object {
        const val CODE = "SENDER_NOT_LISTED"
        const val NOT_LISTED = "This device is not in the device list"
        const val CANNOT_CHECK = "The device list cannot be checked"
        private const val TAG = "ListedSenderGuard"
    }
}
