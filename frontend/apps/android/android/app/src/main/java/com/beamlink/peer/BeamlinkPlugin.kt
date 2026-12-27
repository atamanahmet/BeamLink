package com.beamlink.peer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.beamlink.peer.event.PluginEvents
import com.beamlink.peer.event.PluginJson
import com.beamlink.peer.event.ProgressBus
import com.beamlink.peer.net.AddressGuard
import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.net.PeerListController
import com.beamlink.peer.register.NexusPinController
import com.beamlink.peer.security.ProbeFailure
import com.beamlink.peer.receive.ReceiveController
import com.beamlink.peer.receive.ReceiveForegroundService
import com.beamlink.peer.send.TargetDeviceId
import com.beamlink.peer.send.SendController
import com.beamlink.peer.send.TransferForegroundService
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginHandle
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Bridges WebView calls to registration, peers, send, and receive. No networking here.
 */
@CapacitorPlugin(
    name = "Beamlink",
    permissions = [
        Permission(
            strings = [Manifest.permission.POST_NOTIFICATIONS],
            alias = "notifications",
        ),
    ],
)
class BeamlinkPlugin : Plugin() {

    private val nexusClient = NexusClient()
    private val cancelExecutor = Executors.newSingleThreadExecutor()
    private val probeExecutor = Executors.newSingleThreadExecutor()
    private var pickCall: PluginCall? = null
    private val events = PluginEvents { name, payload, retain ->
        notifyListeners(name, payload, retain)
    }
    private val pins by lazy { NexusPinController(AppGraph.registration) }
    private val sender = SendController(
        hasTokens = { AppGraph.tokenStore.load() != null },
        isSending = { TransferForegroundService.isSending() },
        hasPausedJob = { TransferForegroundService.hasPausedJob() },
        requireAllowedHost = { AddressGuard.requireAllowedHost(it) },
        startSend = { startSendService(it) },
        cancelSend = { TransferForegroundService.cancel(context) },
        resumeSend = { TransferForegroundService.resume(context) },
    )
    private val peerList = PeerListController(
        identity = { peerIdentity() },
        nexusUrl = { AppGraph.prefs.nexusUrl },
        tlsPin = { AppGraph.prefs.tlsPin },
        fetchPeers = { url, token -> nexusClient.fetchPeerSummaries(url, token) },
    )
    private val receiver = ReceiveController(
        sessions = { AppGraph.sessions.all() },
        accept = { AppGraph.receiveAnswer.accept(it) },
        decline = { AppGraph.receiveAnswer.decline(it) },
        cancelFromPhone = { AppGraph.receiveCancel.cancelFromPhone() },
        resumeTransfer = { AppGraph.stallResume.resume(it) },
        saveEnabled = { AppGraph.prefs.receiveEnabled = it },
        startService = { ReceiveForegroundService.start(context) },
        stopService = { ReceiveForegroundService.stop(context) },
    )

    override fun load() {
        AppGraph.init(context)
        events.attach()
        if (AppGraph.prefs.receiveEnabled) {
            ReceiveForegroundService.start(context)
        }
    }

    /**
     * Drops this plugin's callbacks only. Leaves a newer plugin's listeners.
     */
    override fun handleOnDestroy() {
        events.detach()
        super.handleOnDestroy()
    }

    /**
     * Pauses enrollment poll while the app is in the background.
     */
    override fun handleOnPause() {
        if (AppGraph.ready) {
            AppGraph.registration.onAppBackground()
        }
        super.handleOnPause()
    }

    /**
     * Pushes the live receive switch and resumes the enrollment poll.
     */
    override fun handleOnResume() {
        events.receiveToggle(ReceiveForegroundService.running, "")
        if (AppGraph.ready) {
            AppGraph.registration.onAppForeground()
        }
        super.handleOnResume()
    }

    /**
     * Returns the stored nexus address.
     */
    @PluginMethod
    fun getNexusAddress(call: PluginCall) {
        val result = JSObject()
        result.put("url", pins.address())
        call.resolve(result)
    }

    /**
     * Validates and stores the nexus address.
     */
    @PluginMethod
    fun setNexusAddress(call: PluginCall) {
        val url = call.getString("url") ?: ""
        try {
            pins.setAddress(url)
            call.resolve()
        } catch (e: Exception) {
            call.reject(e.message ?: "Invalid nexus address")
        }
    }

    /**
     * Handshake-only TLS probe. Does not store the pin.
     */
    @PluginMethod
    fun probeNexus(call: PluginCall) {
        val url = call.getString("url") ?: ""
        probeExecutor.execute {
            try {
                val probe = pins.probe(url)
                val result = JSObject()
                result.put("fingerprint", probe.fingerprint)
                result.put("url", probe.url)
                call.resolve(result)
            } catch (e: Exception) {
                call.reject(e.message ?: ProbeFailure.UNREACHABLE)
            }
        }
    }

    /**
     * Stores the pin after the person confirms the probed fingerprint.
     */
    @PluginMethod
    fun confirmNexusPin(call: PluginCall) {
        val url = call.getString("url") ?: ""
        val fingerprint = call.getString("fingerprint") ?: ""
        try {
            pins.confirm(url, fingerprint)
            call.resolve()
        } catch (e: Exception) {
            call.reject(e.message ?: "Nexus TLS confirm failed")
        }
    }

    /**
     * Clears the pin. Re-pin is an explicit user action.
     */
    @PluginMethod
    fun clearNexusPin(call: PluginCall) {
        pins.clear()
        call.resolve()
    }

    /**
     * Pin and last probe snapshot.
     */
    @PluginMethod
    fun getNexusTlsStatus(call: PluginCall) {
        val status = pins.status()
        val result = JSObject()
        result.put("url", status.url)
        result.put("pinSet", status.pinSet)
        result.put("pendingFingerprint", status.pendingFingerprint)
        call.resolve(result)
    }

    /**
     * Returns registration state for the UI.
     */
    @PluginMethod
    fun getRegistrationStatus(call: PluginCall) {
        val (state, message) = AppGraph.registration.status()
        val result = JSObject()
        result.put("state", state)
        result.put("message", message)
        result.put("hasTokens", AppGraph.registration.hasTokens())
        result.put("deviceId", AppGraph.prefs.deviceId)
        result.put("fingerprint", AppGraph.registration.fingerprint())
        call.resolve(result)
    }

    /**
     * Registers with nexus using the desktop contract.
     */
    @PluginMethod
    fun register(call: PluginCall) {
        AppGraph.registration.register()
        call.resolve()
    }

    /**
     * Clears tokens and registers again.
     */
    @PluginMethod
    fun reRegister(call: PluginCall) {
        AppGraph.registration.reRegister()
        call.resolve()
    }

    /**
     * Local reset. Nexus row stays until an admin clicks Remove.
     */
    @PluginMethod
    fun resetDevice(call: PluginCall) {
        AppGraph.deviceReset.run(context.applicationContext)
        events.receiveToggle(false, "")
        call.resolve()
    }

    /**
     * Fetches peer summaries and filters out self by deviceId.
     */
    @PluginMethod
    fun getPeers(call: PluginCall) {
        try {
            val array = JSArray()
            for (peer in peerList.peers()) {
                array.put(PluginJson.peer(peer))
            }
            val result = JSObject()
            result.put("peers", array)
            call.resolve(result)
        } catch (e: Exception) {
            Log.w(TAG, "Peer list failed", e)
            call.reject(e.message ?: "Peer list failed")
        }
    }

    /**
     * Opens the system multi-document picker. Same SharedFileItem shape as share.
     */
    @PluginMethod
    fun pickFiles(call: PluginCall) {
        pickCall?.reject("Cancelled")
        call.setKeepAlive(true)
        pickCall = call
        val host = activity as? MainActivity
        if (host == null) {
            pickCall = null
            call.reject("Picker unavailable")
            return
        }
        host.launchDocumentPicker()
    }

    /**
     * Resolves pickFiles with content URI metadata. Does not copy bytes.
     */
    fun onDocumentsPicked(uris: List<Uri>) {
        val call = pickCall ?: return
        pickCall = null
        val resolver = context.contentResolver
        val files = JSArray()
        for (uri in uris) {
            try {
                resolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Session grant from the picker is enough for this send.
            }
            files.put(ContentUriMeta.read(resolver, uri))
        }
        val result = JSObject()
        result.put("files", files)
        call.resolve(result)
    }

    /**
     * Starts foreground send for shared file refs (uri, name, size).
     */
    @PluginMethod
    fun sendFiles(call: PluginCall) {
        try {
            sender.send(
                SendController.Request(
                    files = sendFilesOf(call.getArray("files")),
                    targetIp = call.getString("targetIp") ?: "",
                    targetDeviceId = call.getString("targetDeviceId"),
                    tlsFingerprint = call.getString("tlsFingerprint")?.takeIf { it.isNotBlank() },
                    tlsPort = call.data.optInt("tlsPort", -1).takeIf { it > 0 },
                ),
            )
            call.resolve()
        } catch (e: Exception) {
            Log.w(TAG, "Send refused", e)
            call.reject(e.message ?: "Send failed")
        }
    }

    /**
     * Cancels the active foreground send.
     */
    @PluginMethod
    fun cancelSend(call: PluginCall) {
        sender.cancel()
        call.resolve()
    }

    /**
     * Restarts a paused send from the receiver offset. User must be in the app.
     */
    @PluginMethod
    fun resumeSend(call: PluginCall) {
        try {
            sender.resume()
            call.resolve()
        } catch (e: Exception) {
            Log.w(TAG, "Resume send refused", e)
            call.reject(e.message ?: "Resume failed")
        }
    }

    /**
     * Returns whether the receive foreground service is running.
     */
    @PluginMethod
    fun getReceiveEnabled(call: PluginCall) {
        val result = JSObject()
        result.put("enabled", ReceiveForegroundService.running)
        call.resolve(result)
    }

    /**
     * Last send and receive slot snapshots owned by native.
     */
    @PluginMethod
    fun getTransferSlots(call: PluginCall) {
        val slots = JSArray()
        for (slot in ProgressBus.snapshot()) {
            slots.put(PluginJson.progress(slot))
        }
        val result = JSObject()
        result.put("slots", slots)
        call.resolve(result)
    }

    /**
     * Turns the receive foreground service on or off. Default is off.
     */
    @PluginMethod
    fun setReceiveEnabled(call: PluginCall) {
        val enabled = call.getBoolean("enabled") ?: false
        if (enabled) {
            maybeRequestNotifications()
        }
        receiver.setEnabled(enabled)
        val result = JSObject()
        result.put("enabled", enabled)
        call.resolve(result)
    }

    /**
     * Dark status bar icons when light is true. Light icons when false.
     */
    @PluginMethod
    fun setStatusBarLight(call: PluginCall) {
        val light = call.getBoolean("light") ?: false
        val host = activity
        if (host == null) {
            call.reject("Activity unavailable")
            return
        }
        host.runOnUiThread {
            val window = host.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = light
            call.resolve()
        }
    }

    /**
     * Returns the stored disk reserve in bytes.
     */
    @PluginMethod
    fun getMinFreeSpaceBytes(call: PluginCall) {
        val result = JSObject()
        result.put("value", AppGraph.prefs.minFreeSpaceBytes)
        call.resolve(result)
    }

    /**
     * Saves the disk reserve in bytes and refreshes the in-memory provider.
     */
    @PluginMethod
    fun setMinFreeSpaceBytes(call: PluginCall) {
        val value = call.getLong("value")
        if (value == null) {
            call.reject("value is required")
            return
        }
        try {
            AppGraph.prefs.minFreeSpaceBytes = value
            AppGraph.diskReserveProvider.refresh()
        } catch (e: IllegalArgumentException) {
            call.reject(e.message ?: "Invalid setting value")
            return
        }
        val result = JSObject()
        result.put("value", AppGraph.prefs.minFreeSpaceBytes)
        call.resolve(result)
    }

    @PluginMethod
    fun getIncoming(call: PluginCall) {
        val requests = JSArray()
        for (offer in receiver.incoming()) {
            requests.put(PluginJson.incoming(offer))
        }
        call.resolve(JSObject().put("requests", requests))
    }

    @PluginMethod
    fun acceptIncoming(call: PluginCall) {
        answerIncoming(call) { receiver.accept(it) }
    }

    @PluginMethod
    fun declineIncoming(call: PluginCall) {
        answerIncoming(call) { receiver.decline(it) }
    }

    @PluginMethod
    fun getReceiveConfirmation(call: PluginCall) {
        call.resolve(JSObject().put("required", AppGraph.prefs.receiveConfirmationRequired))
    }

    @PluginMethod
    fun putReceiveConfirmation(call: PluginCall) {
        val required = call.getBoolean("required")
        if (required == null) {
            call.reject("required is missing")
            return
        }
        AppGraph.prefs.receiveConfirmationRequired = required
        call.resolve()
    }

    /**
     * Runs an answer off the main thread and reports the reason when it fails.
     */
    private fun answerIncoming(call: PluginCall, answer: (UUID) -> Unit) {
        val id = TargetDeviceId.parseUuidOrNull(call.getString("id"))
        if (id == null) {
            call.reject("id required")
            return
        }
        cancelExecutor.execute {
            try {
                answer(id)
                call.resolve()
            } catch (e: Exception) {
                call.reject(e.message ?: "Answer failed")
            }
        }
    }

    /**
     * Cancels inbound transfers and notifies each sender.
     */
    @PluginMethod
    fun cancelReceive(call: PluginCall) {
        cancelExecutor.execute {
            receiver.cancel()
        }
        call.resolve()
    }

    /**
     * Resumes a paused receive. Stays paused when disk is still short.
     */
    @PluginMethod
    fun resumeReceive(call: PluginCall) {
        cancelExecutor.execute {
            try {
                receiver.resume()
                call.resolve()
            } catch (e: Exception) {
                Log.w(TAG, "Resume receive failed", e)
                call.reject(e.message ?: "Resume failed")
            }
        }
    }

    /**
     * Asks the web view to open the transfers screen.
     */
    fun openTransfers() {
        events.openTransfers()
    }

    /**
     * Reads the file refs of a send request.
     */
    private fun sendFilesOf(files: JSArray?): List<SendController.File> {
        if (files == null) return emptyList()
        return (0 until files.length()).map { index ->
            val item = files.getJSONObject(index)
            SendController.File(
                uri = item.optString("uri"),
                name = item.optString("name", "file"),
                size = item.optLong("size", 0L),
            )
        }
    }

    /**
     * Hands a checked send to the foreground service.
     */
    private fun startSendService(request: SendController.Request) {
        TransferForegroundService.startSend(
            context,
            ArrayList(request.files.map { it.uri }),
            ArrayList(request.files.map { it.name }),
            request.files.map { it.size }.toLongArray(),
            request.targetIp,
            requireNotNull(request.targetDeviceId) { "targetDeviceId required" },
            request.tlsFingerprint,
            request.tlsPort,
        )
    }

    /**
     * Own device id and public token, or null before approval.
     */
    private fun peerIdentity(): PeerListController.Identity? {
        val tokens = AppGraph.tokenStore.load() ?: return null
        return PeerListController.Identity(
            deviceId = AppGraph.prefs.deviceId.ifBlank { tokens.deviceId },
            publicToken = tokens.publicToken,
        )
    }

    /**
     * Asks for POST_NOTIFICATIONS on API 33+.
     */
    private fun maybeRequestNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            val host = activity ?: return
            ActivityCompat.requestPermissions(
                host,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                47,
            )
        }
    }

    companion object {
        private const val TAG = "BeamlinkPlugin"

        /**
         * Finds the registered Beamlink plugin on the bridge.
         */
        fun from(handle: PluginHandle?): BeamlinkPlugin? {
            return handle?.instance as? BeamlinkPlugin
        }
    }
}
