package com.beamlink.peer.event

import com.beamlink.peer.AppGraph
import com.beamlink.peer.receive.ReceiveForegroundService
import com.beamlink.peer.send.TransferForegroundService
import com.getcapacitor.JSObject

/**
 * Forwards native events to the web view.
 */
class PluginEvents(
    private val notify: (name: String, payload: JSObject, retain: Boolean) -> Unit,
) {

    private val sendListener: (Long, Long, String, String?) -> Unit =
        { bytes, total, state, error ->
            progress(ProgressBus.Slot(bytes, total, state, error, "send", null, null))
        }

    private val busListener: (Long, Long, String, String?, String, String?, String?) -> Unit =
        { bytes, total, state, error, direction, name, peer ->
            progress(ProgressBus.Slot(bytes, total, state, error, direction, name, peer))
        }

    private val toggleListener: (Boolean, String) -> Unit = { enabled, message ->
        receiveToggle(enabled, message)
    }

    /**
     * Takes over the native callbacks. AppGraph must be ready.
     */
    fun attach() {
        AppGraph.onRegistrationState = { state, message -> registrationState(state, message) }
        AppGraph.onAuthLost = { AppGraph.registration.recoverAfterAuthLoss() }
        AppGraph.onIncomingChanged = { notify("incomingChanged", JSObject(), false) }
        TransferForegroundService.progressListener = sendListener
        ProgressBus.listener = busListener
        ReceiveForegroundService.toggleListener = toggleListener
    }

    /**
     * Drops these callbacks only. Leaves a newer plugin's listeners.
     */
    fun detach() {
        if (TransferForegroundService.progressListener === sendListener) {
            TransferForegroundService.progressListener = null
        }
        if (ReceiveForegroundService.toggleListener === toggleListener) {
            ReceiveForegroundService.toggleListener = null
        }
        if (ProgressBus.listener === busListener) {
            ProgressBus.listener = null
        }
    }

    /**
     * Tells the web view the receive switch state.
     */
    fun receiveToggle(enabled: Boolean, message: String) {
        val payload = JSObject()
        payload.put("enabled", enabled)
        payload.put("message", message)
        notify("receiveToggle", payload, true)
    }

    /**
     * Asks the web view to open the transfers screen.
     */
    fun openTransfers() {
        notify("openTransfers", JSObject(), true)
    }

    private fun registrationState(state: String, message: String) {
        val payload = JSObject()
        payload.put("state", state)
        payload.put("message", message)
        payload.put("hasTokens", AppGraph.tokenStore.load() != null)
        payload.put("fingerprint", AppGraph.registration.fingerprint())
        notify("registrationState", payload, true)
    }

    private fun progress(slot: ProgressBus.Slot) {
        notify("sendProgress", PluginJson.progress(slot), true)
    }
}
