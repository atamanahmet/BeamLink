package com.beamlink.peer.send

import com.beamlink.peer.receive.AwaitingReceiveRule
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.util.Log
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import com.beamlink.peer.R
import com.beamlink.peer.config.DeviceDefaults
import com.beamlink.peer.event.ProgressBus
import com.beamlink.peer.net.PeerTransferClient
import com.beamlink.peer.receive.DiskReserve
import com.beamlink.peer.security.TokenStore
import com.beamlink.peer.service.TransferPartyGuard
import com.beamlink.peer.util.WifiIpv4
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Foreground dataSync service so send survives the screen turning off.
 */
class TransferForegroundService : Service() {

    private val executor = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val pauseReason = AtomicReference<String?>(null)
    private val peerCancelled = AtomicBoolean(false)
    private val held = AtomicBoolean(false)
    private val heldReason = AtomicReference<String?>(null)
    private val answered = Semaphore(0)
    private val awaitingStore by lazy { AwaitingSendStore(this) }
    private val peerClient = PeerTransferClient()
    private var lastName: String? = null
    private var lastPeer: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelled.set(true)
                peerClient.cancel()
                pausedJob = null
                emitCancelled()
                val saved = awaitingStore.load()
                if (saved != null && !sending.get()) {
                    executor.execute { dropSaved(saved) }
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CHECK -> {
                if (sending.get()) {
                    return START_NOT_STICKY
                }
                val saved = awaitingStore.load()
                if (saved == null) {
                    startAsForeground(WAITING_TEXT)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                beginSend(saved, resume = true)
            }
            ACTION_SEND -> {
                val job = SendJob(
                    uris = intent.getStringArrayListExtra(EXTRA_URIS) ?: arrayListOf(),
                    names = intent.getStringArrayListExtra(EXTRA_NAMES) ?: arrayListOf(),
                    sizes = intent.getLongArrayExtra(EXTRA_SIZES) ?: LongArray(0),
                    targetIp = intent.getStringExtra(EXTRA_TARGET_IP) ?: "",
                    targetPort = intent.getIntExtra(EXTRA_TARGET_PORT, 0),
                    targetDeviceId = intent.getStringExtra(EXTRA_TARGET_DEVICE_ID) ?: "",
                    tlsFingerprint = intent.getStringExtra(EXTRA_TLS_FINGERPRINT),
                    tlsPort = intent.getIntExtra(EXTRA_TLS_PORT, -1).takeIf { it > 0 },
                )
                beginSend(job, resume = false)
            }
            ACTION_RESUME -> {
                if (sending.get()) {
                    return START_NOT_STICKY
                }
                val job = pausedJob
                if (job == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                beginSend(job, resume = true)
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Starts foreground send on the worker thread. Caller must be in the foreground.
     */
    private fun beginSend(job: SendJob, resume: Boolean) {
        if (!sending.compareAndSet(false, true)) {
            return
        }
        cancelled.set(false)
        paused.set(false)
        peerCancelled.set(false)
        pauseReason.set(null)
        answered.drainPermits()
        pauseHandler = this::onPeerPause
        resumeHandler = this::onPeerResume
        cancelHandler = this::onPeerCancel
        liveJob = job
        if (!resume) {
            pausedJob = null
        }
        startAsForeground(SENDING_TEXT)
        executor.execute {
            try {
                sendAndWait(job, resume)
            } finally {
                liveJob = null
                sending.set(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    /**
     * Pauses the send and drops foreground when Android ends the dataSync window.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        pauseReason.set(
            "Android stopped background sending after a long time. Open the app to check the transfer.",
        )
        paused.set(true)
        cancelled.set(true)
        peerClient.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        postTimeoutNotice()
        stopSelf()
    }

    /**
     * Runs the send. When the receiver holds the file, saves the job and waits for the answer, then continues.
     */
    private fun sendAndWait(job: SendJob, resume: Boolean) {
        if (!resume) {
            awaitingStore.load()?.let { dropSaved(it) }
        }
        var again = resume
        var keepSaved = false
        while (true) {
            held.set(false)
            runSend(job, again)
            if (!held.get()) {
                break
            }
            awaitingJob = job
            awaitingStore.save(job)
            startAsForeground(heldText(heldReason.get()))
            if (!waitForAnswer()) {
                keepSaved = paused.get()
                if (!keepSaved) {
                    endWaitingSend(job)
                }
                break
            }
            startAsForeground(SENDING_TEXT)
            again = true
        }
        if (keepSaved) {
            awaitingJob = job
        } else {
            awaitingJob = null
            awaitingStore.clear()
        }
    }

    /**
     * True when the receiver answered, false when the send was cancelled or Android ended the service.
     */
    private fun waitForAnswer(): Boolean {
        while (!cancelled.get()) {
            if (answered.tryAcquire(WAIT_SLICE_SECONDS, TimeUnit.SECONDS)) {
                return true
            }
        }
        return false
    }

    /**
     * Ends a waiting send. Tells the receiver unless the receiver itself cancelled.
     */
    private fun endWaitingSend(job: SendJob) {
        if (!peerCancelled.get()) {
            notifyReceiverCancel(job)
        }
        emitCancelled()
    }

    /**
     * Forgets a saved waiting send and tells the receiver.
     */
    private fun dropSaved(job: SendJob) {
        notifyReceiverCancel(job)
        awaitingStore.clear()
        awaitingJob = null
        job.transferId?.let { AwaitingSendNotifier.cancel(this, it) }
    }

    /**
     * Best effort cancel-notify so the receiver stops waiting.
     */
    private fun notifyReceiverCancel(job: SendJob) {
        val id = job.transferId ?: return
        val tokens = TokenStore(this).load() ?: return
        try {
            peerClient.notifyCancel(
                job.targetIp,
                job.targetPort,
                id,
                tokens.publicToken,
                tokens.publicId,
                job.tlsFingerprint,
                job.tlsPort,
            )
        } catch (_: Exception) {
        }
    }

    /**
     * Shows the last send as cancelled unless it already ended.
     */
    private fun emitCancelled() {
        val slot = ProgressBus.snapshot().find { it.direction == "send" } ?: return
        if (slot.state == "completed" || slot.state == "cancelled") {
            return
        }
        lastName = slot.name
        lastPeer = slot.peer
        emitProgress(slot.bytes, slot.total, "cancelled", "Cancelled")
    }

    /**
     * Wakes the waiting send when the receiver accepts.
     */
    private fun onPeerResume(transferId: UUID): Boolean {
        if (liveJob?.transferId != transferId) {
            return false
        }
        answered.release()
        return true
    }

    /**
     * Stops the send when the receiver cancels or declines.
     */
    private fun onPeerCancel(transferId: UUID): Boolean {
        if (liveJob?.transferId != transferId) {
            return false
        }
        peerCancelled.set(true)
        cancelled.set(true)
        peerClient.cancel()
        return true
    }

    /**
     * Sends files in order. Resume starts at the saved file and receiver offset.
     */
    private fun runSend(job: SendJob, resume: Boolean) {
        val tokens = TokenStore(this).load()
        if (tokens == null) {
            emitProgress(0L, 0L, "error", "Waiting for approval. Tokens not available.")
            pausedJob = null
            return
        }
        val uris = job.uris
        val names = job.names
        val sizes = job.sizes
        var total = 0L
        for (i in uris.indices) {
            total += if (i < sizes.size) sizes[i] else 0L
        }
        if (total <= 0L) {
            total = uris.size.toLong()
        }
        val startIndex = if (resume) job.fileIndex.coerceIn(0, uris.size) else 0
        if (!resume) {
            job.fileIndex = 0
            job.transferId = null
        }
        var sent = 0L
        for (j in 0 until startIndex) {
            sent += if (j < sizes.size) sizes[j] else 0L
        }
        lastPeer = job.targetDeviceId
        lastName = names.getOrNull(startIndex) ?: names.firstOrNull()
        emitProgress(sent, total, "sending", null)
        try {
            val sourceIp = WifiIpv4.resolve()
            for (i in startIndex until uris.size) {
                if (cancelled.get()) {
                    if (!paused.get()) {
                        pausedJob = null
                    } else {
                        pausedJob = job
                    }
                    emitProgress(
                        sent,
                        total,
                        if (paused.get()) "paused" else "cancelled",
                        if (paused.get()) pauseText(pauseReason.get()) else "Cancelled",
                    )
                    return
                }
                val uri = Uri.parse(uris[i])
                val name = names.getOrNull(i)?.takeIf { it.isNotBlank() } ?: "file"
                lastName = name
                val size = if (i < sizes.size && sizes[i] > 0) {
                    sizes[i]
                } else {
                    querySize(uri)
                }
                val fileBase = sent
                val resumeId = if (resume && i == startIndex) job.transferId else null
                val transferId = resumeId ?: UUID.randomUUID()
                job.fileIndex = i
                job.transferId = transferId
                if (SendResumeRule.skipRegister(resumeId)) {
                    try {
                        peerClient.notifyResume(
                            job.targetIp,
                            job.targetPort,
                            transferId,
                            tokens.publicToken,
                            tokens.publicId,
                            job.tlsFingerprint,
                            job.tlsPort,
                        )
                    } catch (e: PeerTransferClient.ChunkHttpException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("TransferService", "Resume notify failed", e)
                    }
                }
                val input = try {
                    contentResolver.openInputStream(uri)
                } catch (e: Exception) {
                    if (SourceReopenRule.cannotReopen(null, e)) {
                        pausedJob = null
                        emitProgress(sent, total, "error", SourceReopenRule.DETAIL)
                        return
                    }
                    throw e
                }
                if (SourceReopenRule.cannotReopen(input, null) || input == null) {
                    pausedJob = null
                    emitProgress(sent, total, "error", SourceReopenRule.DETAIL)
                    return
                }
                input.use { stream ->
                    peerClient.sendFile(
                        targetIp = job.targetIp,
                        targetPort = job.targetPort,
                        sourceDeviceId = tokens.deviceId,
                        publicToken = tokens.publicToken,
                        publicId = tokens.publicId,
                        fileName = name,
                        fileSize = size,
                        sourceIp = sourceIp,
                        sourcePort = DeviceDefaults.DEVICE_PORT,
                        readChunk = { buffer -> stream.read(buffer) },
                        onProgress = { fileSent ->
                            sent = fileBase + fileSent
                            emitProgress(sent, total, "sending", null)
                        },
                        isCancelled = { cancelled.get() },
                        tlsFingerprint = job.tlsFingerprint,
                        tlsPort = job.tlsPort,
                        transferId = transferId,
                        skipRegister = SendResumeRule.skipRegister(resumeId),
                    )
                }
                sent = fileBase + size
                emitProgress(sent, total, "sending", null)
            }
            pausedJob = null
            emitProgress(total, total, "completed", null)
        } catch (e: PeerTransferClient.CancelledException) {
            if (paused.get()) {
                pausedJob = job
                emitProgress(sent, total, "paused", pauseText(pauseReason.get()))
            } else {
                pausedJob = null
                emitProgress(sent, total, "cancelled", "Cancelled")
            }
        } catch (e: PeerTransferClient.ChunkHttpException) {
            if (AwaitingAcceptRule.isAwaiting(e.statusCode, e.code)) {
                heldReason.set(e.pauseReason)
                held.set(true)
                pausedJob = null
                emitProgress(sent, total, "awaiting", e.pauseReason)
            } else if (e.statusCode == 507) {
                pausedJob = job
                emitProgress(sent, total, "paused", DiskReserve.DETAIL)
            } else {
                pausedJob = null
                emitProgress(sent, total, "error", e.message ?: "Send failed")
            }
        } catch (e: Exception) {
            if (paused.get()) {
                pausedJob = job
                emitProgress(sent, total, "paused", pauseText(pauseReason.get()))
            } else {
                pausedJob = null
                emitProgress(
                    sent,
                    total,
                    "error",
                    ConnectTimeoutText.of(e, job.targetIp) ?: e.message ?: "Send failed",
                )
            }
        }
    }

    /**
     * Stops the in-flight send when the receiver pause-notify matches.
     */
    private fun onPeerPause(transferId: UUID, reason: String?) {
        if (peerClient.activeTransferId != transferId) {
            return
        }
        pauseReason.set(reason)
        paused.set(true)
        cancelled.set(true)
        peerClient.cancel()
    }

    /**
     * Notification text while the receiver refuses chunks.
     */
    private fun heldText(reason: String?): String {
        return if (reason == AwaitingReceiveRule.REASON) WAITING_TEXT else PAUSED_BY_RECEIVER_TEXT
    }

    /**
     * Maps INSUFFICIENT_DISK to the shared mapper text.
     */
    private fun pauseText(reason: String?): String {
        if (reason.isNullOrBlank() || reason == DiskReserve.CODE) {
            return DiskReserve.DETAIL
        }
        return reason
    }

    private fun querySize(uri: Uri): Long {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst() && sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                return cursor.getLong(sizeIndex)
            }
        }
        return 0L
    }

    private fun startAsForeground(text: String) {
        ensureChannel()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BeamLink")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setOngoing(true)
            .build()
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Transfers",
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    /**
     * Posts the Android time-limit notice on the send channel.
     */
    private fun postTimeoutNotice() {
        ensureChannel()
        val text =
            "Android stopped background sending after a long time. Open the app to check the transfer."
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BeamLink")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setAutoCancel(true)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(TIMEOUT_NOTICE_ID, notification)
    }

    private fun emitProgress(bytes: Long, total: Long, state: String, error: String?) {
        progressListener?.invoke(bytes, total, state, error)
        ProgressBus.emit(bytes, total, state, error, "send", lastName, lastPeer)
    }

    companion object {
        const val ACTION_SEND = "com.beamlink.peer.SEND"
        const val ACTION_RESUME = "com.beamlink.peer.RESUME_SEND"
        const val ACTION_CANCEL = "com.beamlink.peer.CANCEL_SEND"
        const val ACTION_CHECK = "com.beamlink.peer.CHECK_SEND"

        @Volatile
        private var pausedJob: SendJob? = null

        @Volatile
        private var liveJob: SendJob? = null

        @Volatile
        private var awaitingJob: SendJob? = null

        @Volatile
        private var appContext: Context? = null

        private val sending = AtomicBoolean(false)
        const val EXTRA_URIS = "uris"
        const val EXTRA_NAMES = "names"
        const val EXTRA_SIZES = "sizes"
        const val EXTRA_TARGET_IP = "targetIp"
        const val EXTRA_TARGET_PORT = "targetPort"
        const val EXTRA_TARGET_DEVICE_ID = "targetDeviceId"
        const val EXTRA_TLS_FINGERPRINT = "tlsFingerprint"
        const val EXTRA_TLS_PORT = "tlsPort"

        private const val CHANNEL_ID = "beamlink_transfers"
        private const val NOTIFICATION_ID = 46
        private const val TIMEOUT_NOTICE_ID = 48
        private const val SENDING_TEXT = "Sending files…"
        private const val WAITING_TEXT = "Waiting for the receiver…"
        private const val PAUSED_BY_RECEIVER_TEXT = "Paused by the receiver…"
        private const val WAIT_SLICE_SECONDS = 1L

        @Volatile
        var progressListener: ((Long, Long, String, String?) -> Unit)? = null

        @Volatile
        var pauseHandler: ((UUID, String?) -> Unit)? = null

        @Volatile
        var resumeHandler: ((UUID) -> Boolean)? = null

        @Volatile
        var cancelHandler: ((UUID) -> Boolean)? = null

        /**
         * Loads the saved waiting send so peer notifies can find it after the app restarted.
         */
        fun restoreAwaiting(context: Context) {
            appContext = context.applicationContext
            awaitingJob = AwaitingSendStore(context).load()
        }

        /**
         * Wakes the live send, or tells the user to open the app when the send is only saved.
         */
        fun applyPeerResume(transferId: UUID, callerDeviceId: UUID) {
            val target = targetDeviceIdFor(transferId) ?: return
            TransferPartyGuard.requireParty(callerDeviceId, null, target)
            if (resumeHandler?.invoke(transferId) == true) {
                return
            }
            val saved = awaitingJob ?: return
            if (saved.transferId == transferId) {
                appContext?.let {
                    AwaitingSendNotifier.showAccepted(it, saved.names.firstOrNull() ?: "file", transferId)
                }
            }
        }

        /**
         * Stops the live send, or drops the saved one, when the receiver cancels.
         */
        fun applyPeerCancel(transferId: UUID, callerDeviceId: UUID) {
            val target = targetDeviceIdFor(transferId) ?: return
            TransferPartyGuard.requireParty(callerDeviceId, null, target)
            if (cancelHandler?.invoke(transferId) == true) {
                return
            }
            val context = appContext ?: return
            AwaitingSendStore(context).clear()
            awaitingJob = null
            AwaitingSendNotifier.cancel(context, transferId)
            ProgressBus.snapshot().find { it.direction == "send" }?.let {
                ProgressBus.emit(it.bytes, it.total, "cancelled", "Cancelled", "send", it.name, it.peer)
            }
        }

        /**
         * Asks again for a saved waiting send. Call only while the app is in the foreground.
         */
        fun checkSaved(context: Context) {
            if (sending.get() || AwaitingSendStore(context).load() == null) {
                return
            }
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_CHECK
            }
            context.startForegroundService(intent)
        }

        /**
         * Applies pause-notify to the live send slot when the id matches.
         */
        fun applyPeerPause(transferId: UUID, reason: String?, callerDeviceId: UUID) {
            TransferPartyGuard.requireParty(callerDeviceId, null, targetDeviceIdFor(transferId))
            pauseHandler?.invoke(transferId, reason)
        }

        private fun targetDeviceIdFor(transferId: UUID): String? {
            val live = liveJob
            if (live != null && live.transferId == transferId) {
                return live.targetDeviceId
            }
            val paused = pausedJob
            if (paused != null && paused.transferId == transferId) {
                return paused.targetDeviceId
            }
            val waiting = awaitingJob
            if (waiting != null && waiting.transferId == transferId) {
                return waiting.targetDeviceId
            }
            return null
        }

        /**
         * Starts the foreground send.
         */
        fun startSend(
            context: Context,
            uris: ArrayList<String>,
            names: ArrayList<String>,
            sizes: LongArray,
            targetIp: String,
            targetPort: Int,
            targetDeviceId: String,
            tlsFingerprint: String?,
            tlsPort: Int?,
        ) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_SEND
                putStringArrayListExtra(EXTRA_URIS, uris)
                putStringArrayListExtra(EXTRA_NAMES, names)
                putExtra(EXTRA_SIZES, sizes)
                putExtra(EXTRA_TARGET_IP, targetIp)
                putExtra(EXTRA_TARGET_PORT, targetPort)
                putExtra(EXTRA_TARGET_DEVICE_ID, targetDeviceId)
                putExtra(EXTRA_TLS_FINGERPRINT, tlsFingerprint)
                putExtra(EXTRA_TLS_PORT, tlsPort ?: -1)
            }
            context.startForegroundService(intent)
        }

        /**
         * Requests cancel of the active send.
         */
        fun cancel(context: Context) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }

        /**
         * True while a send is running.
         */
        fun isSending(): Boolean = sending.get()

        /**
         * True when a paused send can restart from the saved job.
         */
        fun hasPausedJob(): Boolean {
            return pausedJob != null && !sending.get()
        }

        /**
         * Restarts the paused send. Caller must be in the foreground.
         */
        fun resume(context: Context) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_RESUME
            }
            context.startForegroundService(intent)
        }
    }
}
