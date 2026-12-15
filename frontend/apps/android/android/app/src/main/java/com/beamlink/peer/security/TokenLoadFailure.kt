package com.beamlink.peer.security

import org.json.JSONException
import java.security.InvalidKeyException
import javax.crypto.AEADBadTagException

/**
 * Tells a broken token file from a passing Keystore error.
 */
object TokenLoadFailure {

    /**
     * True when the file can never be read again, so it may be deleted.
     */
    fun isPermanent(e: Exception): Boolean {
        return e is AEADBadTagException || e is InvalidKeyException || e is JSONException
    }
}
