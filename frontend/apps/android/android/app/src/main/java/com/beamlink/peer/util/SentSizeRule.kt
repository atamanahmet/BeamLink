package com.beamlink.peer.util

/**
 * A send is done only when every byte of the file was sent.
 */
object SentSizeRule {

    /**
     * Throws when the stream ended before or after the announced file size.
     */
    fun requireComplete(sent: Long, fileSize: Long) {
        check(sent == fileSize) { "File changed while sending: sent $sent of $fileSize bytes" }
    }
}
