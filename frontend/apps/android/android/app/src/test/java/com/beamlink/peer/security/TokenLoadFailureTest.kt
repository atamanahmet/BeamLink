package com.beamlink.peer.security

import org.json.JSONException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.InvalidKeyException
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException

class TokenLoadFailureTest {

    @Test
    fun brokenFileOrDeadKeyIsPermanent() {
        assertTrue(TokenLoadFailure.isPermanent(AEADBadTagException("tag")))
        assertTrue(TokenLoadFailure.isPermanent(InvalidKeyException("key gone")))
        assertTrue(TokenLoadFailure.isPermanent(JSONException("bad json")))
    }

    @Test
    fun passingKeystoreOrDiskErrorKeepsTheFile() {
        assertFalse(TokenLoadFailure.isPermanent(KeyStoreException("busy")))
        assertFalse(TokenLoadFailure.isPermanent(IOException("disk")))
        assertFalse(TokenLoadFailure.isPermanent(IllegalStateException("other")))
    }
}
