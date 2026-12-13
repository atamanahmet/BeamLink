package com.beamlink.peer.send

import android.content.Context

/**
 * Keeps the one send that waits for the receiver, so the phone can ask again after it was closed.
 */
class AwaitingSendStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        FILE,
        Context.MODE_PRIVATE,
    )

    /**
     * Saves the job before the service starts to wait.
     */
    fun save(job: SendJob) {
        prefs.edit().putString(KEY, job.toJson()).commit()
    }

    /**
     * The saved job, or null if none or unreadable.
     */
    fun load(): SendJob? {
        return prefs.getString(KEY, null)?.let(SendJob::fromJson)
    }

    /**
     * Forgets the saved job.
     */
    fun clear() {
        prefs.edit().remove(KEY).commit()
    }

    private companion object {
        const val FILE = "awaiting_send"
        const val KEY = "job"
    }
}
