package com.beamlink.peer.send

/**
 * Files to send must come from a content provider, never from a file path.
 */
object SendUriRule {
    fun allows(uri: String): Boolean = uri.startsWith("content://")
}
