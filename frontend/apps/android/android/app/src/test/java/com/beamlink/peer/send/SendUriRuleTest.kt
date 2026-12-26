package com.beamlink.peer.send

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendUriRuleTest {

    @Test
    fun allowsContentUri() {
        assertTrue(SendUriRule.allows("content://media/external/file/12"))
    }

    @Test
    fun refusesFilePathsToAppData() {
        assertFalse(SendUriRule.allows("file:///data/data/com.beamlink.peer/shared_prefs/nexus.xml"))
        assertFalse(SendUriRule.allows("/data/data/com.beamlink.peer/files/key"))
        assertFalse(SendUriRule.allows(""))
    }
}
