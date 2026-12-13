package com.beamlink.peer.receive

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import com.beamlink.peer.MainActivity
import com.beamlink.peer.R
import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.security.TokenStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * One heads-up notification per waiting send, with Accept and Decline.
 */
object ReceiveRequestNotifier {

    private const val CHANNEL_ID = "requests"
    private val shown = ConcurrentHashMap.newKeySet<UUID>()
    private val nexusClient = NexusClient()

    /**
     * Shows new offers and removes answered ones. Reads the network, call off the main thread.
     */
    fun sync(context: Context, offers: List<IncomingOffer>) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        val live = offers.map { it.id }.toSet()
        for (id in shown.toList()) {
            if (id !in live) {
                shown.remove(id)
                manager.cancel(id.hashCode())
            }
        }
        for (offer in offers) {
            if (shown.add(offer.id)) {
                show(app, offer)
            }
        }
    }

    /**
     * Replaces the offer text, used when Accept could not be applied.
     */
    fun showProblem(context: Context, offerId: UUID, text: String) {
        val app = context.applicationContext
        ensureChannel(app)
        val notification = builder(app, offerId)
            .setContentTitle("Could not accept")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .build()
        app.getSystemService(NotificationManager::class.java)
            .notify(offerId.hashCode(), notification)
    }

    private fun show(app: Context, offer: IncomingOffer) {
        ensureChannel(app)
        val count = offer.transferIds.size
        val files = if (count == 1) "1 file" else "$count files"
        val size = Formatter.formatShortFileSize(app, offer.totalSize)
        val builder = builder(app, offer.id)
            .setContentTitle("${senderName(app, offer)} wants to send you files")
            .setContentText("${offer.name} ($files, $size)")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.addAction(
                NotificationCompat.Action.Builder(
                    0,
                    "Accept",
                    answer(app, ReceiveAnswerReceiver.ACTION_ACCEPT, offer.id),
                )
                    .setAuthenticationRequired(true)
                    .build(),
            )
        }
        builder.addAction(0, "Decline", answer(app, ReceiveAnswerReceiver.ACTION_DECLINE, offer.id))
        app.getSystemService(NotificationManager::class.java)
            .notify(offer.id.hashCode(), builder.build())
    }

    private fun builder(app: Context, offerId: UUID): NotificationCompat.Builder {
        val tap = PendingIntent.getActivity(
            app,
            offerId.hashCode(),
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setContentIntent(tap)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
    }

    private fun answer(app: Context, action: String, offerId: UUID): PendingIntent {
        return PendingIntent.getBroadcast(
            app,
            offerId.hashCode(),
            Intent(app, ReceiveAnswerReceiver::class.java)
                .setAction(action)
                .putExtra(ReceiveAnswerReceiver.EXTRA_OFFER_ID, offerId.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun senderName(app: Context, offer: IncomingOffer): String {
        val token = TokenStore(app).load()?.publicToken
        val ip = offer.sourceIp
        val port = offer.sourcePort
        if (token == null || ip.isNullOrBlank() || port == null) {
            return "A device"
        }
        return SenderLookup.find(nexusClient, ip, port, token)?.deviceName ?: "A device"
    }

    private fun ensureChannel(app: Context) {
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Requests", NotificationManager.IMPORTANCE_HIGH),
        )
    }
}
