package com.beamlink.peer.send

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.beamlink.peer.MainActivity
import com.beamlink.peer.R
import com.beamlink.peer.receive.TransferDiskNotifier
import java.util.UUID

/**
 * Tells the user a waiting send was accepted while the phone was in the background.
 */
object AwaitingSendNotifier {

    /**
     * Shows a tap to send notice. Opening the app continues the send.
     */
    fun showAccepted(context: Context, fileName: String, transferId: UUID) {
        val app = context.applicationContext
        TransferDiskNotifier.ensureChannel(app)
        val tap = PendingIntent.getActivity(
            app,
            transferId.hashCode(),
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(app, TransferDiskNotifier.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hex)
            .setContentTitle("Accepted, tap to send")
            .setContentText(fileName)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        app.getSystemService(NotificationManager::class.java)
            .notify(transferId.hashCode(), notification)
    }

    /**
     * Removes the notice when the send ends.
     */
    fun cancel(context: Context, transferId: UUID) {
        context.applicationContext.getSystemService(NotificationManager::class.java)
            .cancel(transferId.hashCode())
    }
}
