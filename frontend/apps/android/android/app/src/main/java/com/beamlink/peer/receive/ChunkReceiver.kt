package com.beamlink.peer.receive

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.beamlink.peer.AppGraph
import com.beamlink.peer.config.DeviceDefaults
import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.net.PeerTransferClient
import com.beamlink.peer.register.NexusPrefs
import com.beamlink.peer.security.TokenStore
import com.beamlink.peer.service.TransferPartyGuard
import com.beamlink.peer.util.FileNameSanitizer
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Prepares pending Downloads rows, writes hashed chunks, clears IS_PENDING on complete.
 */
class ChunkReceiver(
    private val context: Context,
    private val store: ReceiveSessionStore,
    private val publisher: MediaStorePublisher,
    private val prefs: NexusPrefs,
    private val reserveProvider: DiskReserveProvider,
    private val tokenStore: TokenStore,
    private val stallTracker: ReceiveStallTracker,
    private val peerClient: PeerTransferClient = PeerTransferClient(),
    private val nexusClient: NexusClient = NexusClient(),
    private val onOffersChanged: () -> Unit = {},
    private val onProgress: (ReceiveSession) -> Unit,
) {

    private val lock = Any()

    init {
        restorePersisted()
    }

    /**
     * Disk check then create a pending Downloads row. 507 before writing.
     */
    fun prepare(
        transferId: UUID,
        fileName: String,
        fileSize: Long,
        sourceDeviceId: String?,
        sourceIp: String?,
        sourcePort: Int?,
        batchTransferId: UUID?,
        callerDeviceId: UUID,
    ) {
        synchronized(lock) {
            TransferPartyGuard.requireSource(callerDeviceId, sourceDeviceId)
            requireUnused(listOf(transferId))
            prepareBody(
                transferId,
                fileName,
                fileSize,
                sourceDeviceId,
                sourceIp,
                sourcePort,
                batchTransferId,
                skipDiskCheck = false,
            )
            announceIfHeld()
        }
    }

    /**
     * One disk check for the real file-size sum, then prepare each file.
     */
    fun prepareBatch(totalSize: Long, files: List<BatchFile>, callerDeviceId: UUID) {
        synchronized(lock) {
            val batchSource = files.firstOrNull()?.sourceDeviceId
            TransferPartyGuard.requireSource(callerDeviceId, batchSource)
            val required = BatchDiskNeed.requiredBytes(files.map { it.fileSize }, totalSize)
            if (!hasRoom(required)) {
                throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
            }
            requireUnused(files.map { it.transferId })
            rejectIfBusy(files.map { it.transferId }.toSet())
            for (file in files) {
                prepareBody(
                    transferId = file.transferId,
                    fileName = file.fileName,
                    fileSize = file.fileSize,
                    sourceDeviceId = file.sourceDeviceId,
                    sourceIp = file.sourceIp,
                    sourcePort = file.sourcePort,
                    batchTransferId = file.batchTransferId,
                    skipDiskCheck = true,
                )
            }
            announceIfHeld()
        }
    }

    private fun announceIfHeld() {
        if (prefs.receiveConfirmationRequired) {
            onOffersChanged()
        }
    }

    private fun prepareBody(
        transferId: UUID,
        fileName: String,
        fileSize: Long,
        sourceDeviceId: String?,
        sourceIp: String?,
        sourcePort: Int?,
        batchTransferId: UUID?,
        skipDiskCheck: Boolean,
    ) {
        FileSizeRule.requireValid(fileSize)
        if (!skipDiskCheck) {
            rejectIfBusy(setOf(transferId))
        }
        if (!skipDiskCheck && !hasRoom(fileSize)) {
            throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
        }
        val safe = FileNameSanitizer.unique(fileName) { candidate ->
            store.all().any { it.fileName == candidate } ||
                publisher.exists(candidate)
        }
        val waiting = prefs.receiveConfirmationRequired
        val session = ReceiveSession(
            transferId = transferId,
            fileName = safe,
            fileSize = fileSize,
            sourceDeviceId = sourceDeviceId,
            sourceIp = sourceIp,
            sourcePort = sourcePort,
            batchTransferId = batchTransferId,
            tempFile = File(context.filesDir, "$transferId.part"),
            mediaUri = if (waiting) null else publisher.createPending(safe),
        )
        if (waiting) {
            hold(session)
            return
        }
        store.put(session)
        persist(session)
        trackStall(session)
        completeIfEmpty(session)
        onProgress(session)
    }

    /**
     * Keeps the send without a Downloads row until the user answers.
     */
    private fun hold(session: ReceiveSession) {
        session.status = ReceiveSession.PAUSED
        session.pausedBy = "TARGET"
        session.failureReason = AwaitingReceiveRule.REASON
        store.put(session)
        persist(session)
    }

    /**
     * Creates the Downloads rows for waiting files. Throws when there is no room.
     */
    fun accept(transferIds: List<UUID>): List<ReceiveSession> {
        synchronized(lock) {
            val waiting = transferIds.mapNotNull(store::get).filter(AwaitingReceiveRule::isAwaiting)
            if (waiting.isEmpty()) {
                return waiting
            }
            if (!hasRoom(waiting.sumOf { it.fileSize })) {
                throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
            }
            for (session in waiting) {
                session.mediaUri = publisher.createPending(session.fileName)
                session.status = ReceiveSession.ACTIVE
                session.pausedBy = null
                session.failureReason = null
                persist(session)
                trackStall(session)
                completeIfEmpty(session)
                onProgress(session)
            }
            onOffersChanged()
            return waiting
        }
    }

    /**
     * A batch file starts its stall clock with its first chunk, so queued files are not paused.
     */
    private fun trackStall(session: ReceiveSession) {
        if (session.batchTransferId == null || session.confirmedOffset > 0L) {
            stallTracker.touch(session.transferId)
        }
    }

    /**
     * An empty file needs no chunk, so it is complete once its row exists.
     */
    private fun completeIfEmpty(session: ReceiveSession) {
        val uri = session.mediaUri ?: return
        if (SendCompleteRule.shouldMarkComplete(session.status, session.confirmedOffset, session.fileSize)) {
            publish(session, uri)
            session.status = ReceiveSession.COMPLETED
            store.remove(session.transferId)
            prefs.clearReceive(session.transferId.toString())
            stallTracker.remove(session.transferId)
        }
    }

    /**
     * Makes the file visible. A missing Downloads row fails the receive.
     */
    private fun publish(session: ReceiveSession, uri: Uri) {
        try {
            publisher.complete(uri)
        } catch (e: IOException) {
            abort(session, ReceiveSession.FAILED, "FINALIZE_FAILED")
            onProgress(session)
            throw ProtocolException("FINALIZE_FAILED", "Could not finish the file", 500)
        }
    }

    /**
     * A sender must not replace a live receive by reusing its id.
     */
    private fun requireUnused(transferIds: List<UUID>) {
        if (transferIds.any { store.get(it) != null }) {
            throw ProtocolException("TRANSFER_ALREADY_EXISTS", "Transfer already exists", 409)
        }
    }

    /**
     * Hashes chunk bytes then writes at offset.
     */
    fun receiveChunk(
        transferId: UUID,
        offset: Long,
        length: Long,
        chunkBytes: ByteArray,
        chunkSha256Header: String?,
        callerDeviceId: UUID,
    ): ChunkAck {
        val session = store.require(transferId)
        TransferPartyGuard.requireSource(callerDeviceId, session.sourceDeviceId)
        if (session.status == ReceiveSession.PAUSED) {
            throw ProtocolException(
                "TRANSFER_PAUSED",
                "Transfer is paused",
                409,
                pausedBy = session.pausedBy,
                pauseReason = pauseReason(session),
            )
        }
        if (session.status != ReceiveSession.ACTIVE) {
            throw ProtocolException(
                "NOT_ACTIVE",
                "Transfer is not active: ${session.status}",
                500,
            )
        }
        if (length < 0L || length > DeviceDefaults.CHUNK_SIZE_BYTES) {
            throw ProtocolException("INVALID_CHUNK_LENGTH", "Chunk length out of bounds", 400)
        }
        when (ChunkChecksumRule.check(chunkSha256Header, chunkBytes)) {
            ChunkChecksumRule.Result.MISSING -> throw ProtocolException(
                "MISSING_CHUNK_SHA256",
                "X-Chunk-SHA256 header required",
                400,
            )
            ChunkChecksumRule.Result.MISMATCH -> throw ProtocolException(
                "CHUNK_CHECKSUM_MISMATCH",
                "Chunk checksum mismatch",
                422,
            )
            ChunkChecksumRule.Result.OK -> Unit
        }
        val expected = session.confirmedOffset
        when (ReceiveOffsetRule.decide(offset, length, expected)) {
            ReceiveOffsetRule.Decision.DUPLICATE ->
                return ChunkAck(expected, expected >= session.fileSize)
            ReceiveOffsetRule.Decision.ACCEPT -> Unit
            else -> throw ProtocolException(
                "OFFSET_MISMATCH",
                "Unexpected offset. Expected: $expected",
                409,
                expectedOffset = expected,
            )
        }
        val uri = session.mediaUri
            ?: throw ProtocolException("SESSION_NOT_FOUND", "Receiver lost the transfer, send again", 404)
        if (!hasRoom(length)) {
            pauseForDisk(session)
            throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
        }
        try {
            publisher.writeAt(uri, offset, chunkBytes)
        } catch (e: IOException) {
            if (!hasRoom(length)) {
                pauseForDisk(session)
                throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
            }
            throw e
        }
        return synchronized(lock) {
            when (ChunkCommitRule.check(session.status, session.confirmedOffset, expected)) {
                ChunkCommitRule.Result.OK -> Unit
                ChunkCommitRule.Result.NOT_ACTIVE -> throw ProtocolException(
                    "NOT_ACTIVE",
                    "Transfer is not active: ${session.status}",
                    409,
                )
                ChunkCommitRule.Result.OFFSET_CHANGED -> throw ProtocolException(
                    "OFFSET_MISMATCH",
                    "Unexpected offset. Expected: ${session.confirmedOffset}",
                    409,
                    expectedOffset = session.confirmedOffset,
                )
            }
            val newOffset = offset + chunkBytes.size
            session.confirmedOffset = newOffset
            persist(session)
            val complete = newOffset >= session.fileSize
            if (complete) {
                if (newOffset != session.fileSize) {
                    abort(session, ReceiveSession.FAILED, "SIZE_MISMATCH")
                    throw ProtocolException(
                        "SIZE_MISMATCH",
                        "Confirmed size does not match expected size",
                        409,
                    )
                }
                publish(session, uri)
                session.status = ReceiveSession.COMPLETED
                store.remove(transferId)
                prefs.clearReceive(transferId.toString())
                stallTracker.remove(transferId)
            } else {
                stallTracker.touch(transferId)
                if (session.stalledAt != null) {
                    session.stalledAt = null
                    persist(session)
                }
            }
            onProgress(session)
            ChunkAck(newOffset, complete)
        }
    }

    /**
     * Returns the confirmed write offset for resume.
     */
    fun confirmedOffset(transferId: UUID, callerDeviceId: UUID): Long {
        val session = store.require(transferId)
        TransferPartyGuard.requireSource(callerDeviceId, session.sourceDeviceId)
        return session.confirmedOffset
    }

    /**
     * Peer cancel-notify. Requires the caller to be a party.
     */
    fun cancel(transferId: UUID, callerDeviceId: UUID): Boolean {
        val session = store.get(transferId) ?: return false
        TransferPartyGuard.requireParty(callerDeviceId, session.sourceDeviceId, null)
        cancelBody(session)
        return true
    }

    /**
     * Phone-local cancel. No peer party check.
     */
    fun cancelLocal(transferId: UUID) {
        val session = store.get(transferId) ?: return
        cancelBody(session)
    }

    private fun cancelBody(session: ReceiveSession) {
        synchronized(lock) {
            if (session.status == ReceiveSession.ACTIVE || session.status == ReceiveSession.PAUSED) {
                val waiting = AwaitingReceiveRule.isAwaiting(session)
                abort(session, ReceiveSession.CANCELLED, null)
                if (!waiting) {
                    onProgress(session)
                }
            }
        }
    }

    /**
     * Peer fail-notify. Requires the caller to be a party.
     */
    fun fail(transferId: UUID, reason: String?, callerDeviceId: UUID) {
        val session = store.get(transferId) ?: return
        TransferPartyGuard.requireParty(callerDeviceId, session.sourceDeviceId, null)
        failBody(session, reason)
    }

    private fun failBody(session: ReceiveSession, reason: String?) {
        synchronized(lock) {
            if (session.status == ReceiveSession.ACTIVE
                || session.status == ReceiveSession.PAUSED
                || session.status == ReceiveSession.PENDING
            ) {
                val waiting = AwaitingReceiveRule.isAwaiting(session)
                abort(session, ReceiveSession.FAILED, reason)
                if (!waiting) {
                    onProgress(session)
                }
            }
        }
    }

    /**
     * Peer pause-notify. Requires the caller to be a party.
     */
    fun pause(
        transferId: UUID,
        pausedBy: String,
        reason: String? = null,
        callerDeviceId: UUID,
    ): Boolean {
        val session = store.get(transferId) ?: return false
        TransferPartyGuard.requireParty(callerDeviceId, session.sourceDeviceId, null)
        return pauseBody(session, pausedBy, reason)
    }

    /**
     * Phone-local pause. No peer party check.
     */
    fun pauseLocal(transferId: UUID, pausedBy: String, reason: String? = null): Boolean {
        val session = store.get(transferId) ?: return false
        return pauseBody(session, pausedBy, reason)
    }

    private fun pauseBody(
        session: ReceiveSession,
        pausedBy: String,
        reason: String?,
        stalled: Boolean = false,
    ): Boolean {
        if (AwaitingReceiveRule.isAwaiting(session)) {
            return true
        }
        synchronized(lock) {
            session.status = ReceiveSession.PAUSED
            session.pausedBy = pausedBy
            session.stalledAt = if (stalled) session.stalledAt ?: java.time.Instant.now() else null
            if (!reason.isNullOrBlank()) {
                session.failureReason = reason
            }
            persist(session)
            stallTracker.remove(session.transferId)
            onProgress(session)
            if (DiskPauseRule.isReceiverDiskPause(
                    session.status,
                    session.pausedBy,
                    session.failureReason,
                )
            ) {
                TransferDiskNotifier.show(context, session.transferId)
            }
        }
        return true
    }

    /**
     * Pauses a receive that got no data and tells the sender, so it can be resumed on its own.
     */
    fun pauseStalled(transferId: UUID) {
        val session = store.get(transferId) ?: return
        pauseBody(session, "TARGET", null, stalled = true)
        notifySenderPause(session, DeviceDefaults.STALL_REASON)
    }

    /**
     * Continues a stalled receive. The stall mark stays until data arrives.
     */
    fun resumeStalled(transferId: UUID) {
        val session = store.get(transferId) ?: return
        if (session.status != ReceiveSession.PAUSED || session.stalledAt == null) {
            return
        }
        val started = session.stalledAt
        resumeBody(session)
        session.stalledAt = started
        persist(session)
    }

    /**
     * Why a paused receive is paused, for the answer to the sender.
     */
    private fun pauseReason(session: ReceiveSession): String? {
        return if (session.stalledAt != null) DeviceDefaults.STALL_REASON else session.failureReason
    }

    /**
     * Peer resume-notify. Requires the caller to be a party.
     */
    fun resume(transferId: UUID, callerDeviceId: UUID): Boolean {
        val session = store.get(transferId) ?: return false
        TransferPartyGuard.requireParty(callerDeviceId, session.sourceDeviceId, null)
        if (AwaitingReceiveRule.isAwaiting(session)) {
            throw ProtocolException("RESUME_FORBIDDEN", "Waiting for the user to accept", 409)
        }
        resumeBody(session)
        return true
    }

    /**
     * Phone-local resume. No peer party check.
     */
    fun resumeLocal(transferId: UUID) {
        val session = store.get(transferId) ?: return
        if (AwaitingReceiveRule.isAwaiting(session)) {
            return
        }
        resumeBody(session)
    }

    private fun resumeBody(session: ReceiveSession) {
        synchronized(lock) {
            val remaining = session.fileSize - session.confirmedOffset
            val needed = if (remaining < 0L) 0L else remaining
            if (DiskPauseRule.resumeStayPaused(hasRoom(needed))) {
                session.status = ReceiveSession.PAUSED
                session.pausedBy = "TARGET"
                session.failureReason = DiskReserve.CODE
                session.stalledAt = null
                persist(session)
                onProgress(session)
                throw ProtocolException(DiskReserve.CODE, DiskReserve.DETAIL, 507)
            }
            session.status = ReceiveSession.ACTIVE
            session.pausedBy = null
            session.failureReason = null
            session.stalledAt = null
            persist(session)
            stallTracker.touch(session.transferId)
            onProgress(session)
            TransferDiskNotifier.cancel(context, session.transferId)
        }
    }

    /**
     * Pauses every active receive and keeps its partial file. Returns the paused sessions.
     */
    fun pauseAll(): List<ReceiveSession> = synchronized(lock) {
        val active = store.all().filter { it.status == ReceiveSession.ACTIVE }
        for (session in active) {
            pauseBody(session, "TARGET", DeviceDefaults.STOP_REASON)
        }
        active
    }

    /**
     * Tells the senders of paused receives. Makes network calls, so never on the main thread.
     */
    fun notifyPaused(sessions: List<ReceiveSession>) {
        for (session in sessions) {
            notifySenderPause(session, DeviceDefaults.STOP_REASON)
        }
    }

    /**
     * Cancels every live session and deletes its pending entry.
     */
    fun abortAll() {
        synchronized(lock) {
            for (session in store.all().toList()) {
                abort(session, ReceiveSession.CANCELLED, "stopped")
                onProgress(session)
            }
        }
    }

    /**
     * Drops pending Downloads rows with no session.
     */
    fun sweepOrphans() {
        val live = store.all().mapNotNull { it.mediaUri }.toSet()
        publisher.deletePendingExcept(live)
    }

    private fun rejectIfBusy(except: Set<UUID>) {
        val live = store.all().any { session ->
            session.transferId !in except &&
                (
                    session.status == ReceiveSession.ACTIVE ||
                        session.status == ReceiveSession.PAUSED ||
                        session.status == ReceiveSession.PENDING
                    )
        }
        if (live) {
            throw ProtocolException(
                "RECEIVE_IN_PROGRESS",
                "Another receive is already active",
                409,
            )
        }
    }

    private fun abort(session: ReceiveSession, status: String, reason: String?) {
        val waiting = AwaitingReceiveRule.isAwaiting(session)
        session.status = status
        session.failureReason = reason
        session.mediaUri?.let { publisher.delete(it) }
        store.remove(session.transferId)
        prefs.clearReceive(session.transferId.toString())
        stallTracker.remove(session.transferId)
        TransferDiskNotifier.cancel(context, session.transferId)
        if (waiting) {
            onOffersChanged()
        }
    }

    /**
     * True when the Downloads volume covers needed plus reserve.
     */
    private fun hasRoom(bytesNeeded: Long): Boolean {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return DiskReserveRule.allowed(DiskSpace.usableBytes(dir), bytesNeeded, reserveProvider.getBytes())
    }

    /**
     * Pauses TARGET, keeps the pending row, tells the sender.
     */
    private fun pauseForDisk(session: ReceiveSession) {
        synchronized(lock) {
            session.status = ReceiveSession.PAUSED
            session.pausedBy = "TARGET"
            session.failureReason = DiskReserve.CODE
            session.stalledAt = null
            persist(session)
            stallTracker.remove(session.transferId)
            onProgress(session)
            TransferDiskNotifier.show(context, session.transferId)
        }
        notifySenderPause(session)
    }

    /**
     * Best-effort pause-notify to the sender.
     */
    private fun notifySenderPause(session: ReceiveSession, reason: String = DiskReserve.CODE) {
        val tokens = tokenStore.load()
        val ip = session.sourceIp
        val port = session.sourcePort
        if (tokens == null || ip.isNullOrBlank() || port == null) {
            return
        }
        try {
            val listed = SenderLookup.find(nexusClient, ip, port, tokens.publicToken)
            peerClient.notifyPause(
                ip,
                port,
                session.transferId,
                tokens.publicToken,
                tokens.publicId,
                "TARGET",
                reason,
                listed?.tlsFingerprint,
                listed?.tlsPort,
            )
        } catch (_: Exception) {
        }
    }


    /**
     * Writes session fields so a restart can find the pending URI.
     */
    private fun persist(session: ReceiveSession) {
        val json = JSONObject()
            .put("fileName", session.fileName)
            .put("fileSize", session.fileSize)
            .put("confirmedOffset", session.confirmedOffset)
            .put("status", session.status)
            .put("sourceDeviceId", session.sourceDeviceId ?: JSONObject.NULL)
            .put("sourceIp", session.sourceIp ?: JSONObject.NULL)
            .put("sourcePort", session.sourcePort ?: JSONObject.NULL)
            .put("batchTransferId", session.batchTransferId?.toString() ?: JSONObject.NULL)
            .put("mediaUri", session.mediaUri?.toString() ?: JSONObject.NULL)
            .put("pausedBy", session.pausedBy ?: JSONObject.NULL)
            .put("failureReason", session.failureReason ?: JSONObject.NULL)
            .put("stalledAt", session.stalledAt?.toString() ?: JSONObject.NULL)
        prefs.saveReceive(session.transferId.toString(), json.toString())
    }

    /**
     * Reloads pending sessions after a process restart.
     */
    private fun restorePersisted() {
        for ((idText, raw) in prefs.loadReceives()) {
            val id = try {
                UUID.fromString(idText)
            } catch (_: Exception) {
                continue
            }
            val json = try {
                JSONObject(raw)
            } catch (_: Exception) {
                continue
            }
            val uri = JsonStrings.optional(json, "mediaUri")?.let(Uri::parse)
            if (uri != null && !publisher.existsPending(uri)) {
                prefs.clearReceive(idText)
                continue
            }
            val session = ReceiveSession(
                transferId = id,
                fileName = json.optString("fileName"),
                fileSize = json.optLong("fileSize"),
                sourceDeviceId = JsonStrings.optional(json, "sourceDeviceId"),
                sourceIp = JsonStrings.optional(json, "sourceIp"),
                sourcePort = if (json.has("sourcePort") && !json.isNull("sourcePort")) {
                    json.getInt("sourcePort")
                } else {
                    null
                },
                batchTransferId = JsonStrings.optional(json, "batchTransferId")?.let(UUID::fromString),
                tempFile = File(context.filesDir, "$id.part"),
                mediaUri = uri,
                confirmedOffset = json.optLong("confirmedOffset"),
                status = json.optString("status", ReceiveSession.ACTIVE),
                pausedBy = JsonStrings.optional(json, "pausedBy"),
                failureReason = JsonStrings.optional(json, "failureReason"),
                stalledAt = JsonStrings.optional(json, "stalledAt")?.let(java.time.Instant::parse),
            )
            store.put(session)
            if (session.status == ReceiveSession.ACTIVE) {
                trackStall(session)
            }
        }
    }

    data class ChunkAck(val confirmedOffset: Long, val complete: Boolean)

    data class BatchFile(
        val transferId: UUID,
        val fileName: String,
        val fileSize: Long,
        val sourceDeviceId: String?,
        val sourceIp: String?,
        val sourcePort: Int?,
        val batchTransferId: UUID?,
    )
}
