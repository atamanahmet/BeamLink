package com.beamlink.peer.send

/**
 * Checks a send request from the web view and starts, cancels or resumes the send.
 */
class SendController(
    private val hasTokens: () -> Boolean,
    private val isSending: () -> Boolean,
    private val hasPausedJob: () -> Boolean,
    private val requireAllowedHost: (String) -> Unit,
    private val startSend: (Request) -> Unit,
    private val cancelSend: () -> Unit,
    private val resumeSend: () -> Unit,
) {

    data class File(val uri: String, val name: String, val size: Long)

    data class Request(
        val files: List<File>,
        val targetIp: String,
        val targetDeviceId: String?,
        val tlsFingerprint: String?,
        val tlsPort: Int?,
    )

    /**
     * Throws with a message for the user when the request cannot be sent.
     */
    fun send(request: Request) {
        check(hasTokens()) { NO_TOKENS }
        check(!isSending()) { "A send is already running" }
        require(request.files.isNotEmpty()) { "No files to send" }
        val targetDeviceId = requireNotNull(TargetDeviceId.parseUuidOrNull(request.targetDeviceId)) {
            "targetDeviceId required"
        }
        requireAllowedHost(request.targetIp)
        require(request.files.all { SendUriRule.allows(it.uri) }) {
            "Only shared or picked files can be sent"
        }
        startSend(request.copy(targetDeviceId = targetDeviceId.toString()))
    }

    fun cancel() = cancelSend()

    /**
     * Restarts a paused send from the receiver offset.
     */
    fun resume() {
        check(hasTokens()) { NO_TOKENS }
        check(hasPausedJob()) { "Nothing to resume" }
        resumeSend()
    }

    private companion object {
        const val NO_TOKENS = "Waiting for approval. Tokens not available."
    }
}
