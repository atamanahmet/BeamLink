package com.beamlink.peer.receive

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class ReceiveControllerTest {

    private val calls = mutableListOf<String>()

    private fun controller() = ReceiveController(
        sessions = { emptyList() },
        accept = {},
        decline = {},
        cancelFromPhone = {},
        resumeTransfer = { calls.add("resume $it") },
        saveEnabled = { calls.add("save $it") },
        startService = { calls.add("start") },
        stopService = { calls.add("stop") },
    )

    @Test
    fun savesTheSwitchBeforeTheServiceChanges() {
        controller().setEnabled(true)
        controller().setEnabled(false)

        assertEquals(listOf("save true", "start", "save false", "stop"), calls)
    }

    @Test
    fun resumeDoesNothingWithoutAPausedSession() {
        controller().resume()

        assertEquals(emptyList<String>(), calls)
    }
}
