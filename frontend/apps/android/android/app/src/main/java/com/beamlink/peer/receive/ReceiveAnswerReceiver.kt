package com.beamlink.peer.receive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.beamlink.peer.AppGraph
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Handles Accept and Decline pressed on the notification.
 */
class ReceiveAnswerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val offerId = intent.getStringExtra(EXTRA_OFFER_ID)?.let(UUID::fromString) ?: return
        val app = context.applicationContext
        AppGraph.init(app)
        val pending = goAsync()
        executor.execute {
            try {
                if (intent.action == ACTION_ACCEPT) {
                    AppGraph.receiveAnswer.accept(offerId)
                } else if (intent.action == ACTION_DECLINE) {
                    AppGraph.receiveAnswer.decline(offerId)
                }
            } catch (e: Exception) {
                ReceiveRequestNotifier.showProblem(app, offerId, e.message ?: "Accept failed")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACCEPT = "com.beamlink.peer.ACCEPT_RECEIVE"
        const val ACTION_DECLINE = "com.beamlink.peer.DECLINE_RECEIVE"
        const val EXTRA_OFFER_ID = "offerId"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
