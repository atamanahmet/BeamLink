package com.beamlink.peer.register

import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

/**
 * When the device public token has to be replaced.
 */
object TokenRenewRule {

    private const val LEAD_SECONDS = 7L * 24 * 60 * 60

    /**
     * Due seven days before expiry, or at half life for short tokens.
     * An unreadable token is due at once.
     */
    fun isDue(token: String, nowMs: Long): Boolean {
        return try {
            val payload = String(Base64.getUrlDecoder().decode(token.split('.')[1]), Charsets.UTF_8)
            val claims = JSONObject(payload)
            val issued = claims.getLong("iat")
            val expires = claims.getLong("exp")
            nowMs / 1000 >= expires - minOf(LEAD_SECONDS, (expires - issued) / 2)
        } catch (_: IllegalArgumentException) {
            true
        } catch (_: IndexOutOfBoundsException) {
            true
        } catch (_: JSONException) {
            true
        }
    }
}
