// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import android.app.AlertDialog
import android.app.Dialog
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import timber.log.Timber

/**
 * Shows a server DisplayMessage as a dialog window (also on top of the player) for its TimeoutMs, instead of a
 * two-line toast (upstream issue 1867). OK or Back closes it early. A new message replaces the open one.
 */
object RemoteMessageDialog {
    const val DEFAULT_TIMEOUT_MS = 10_000L
    private const val MAX_TIMEOUT_MS = 120_000L

    private var current: Dialog? = null
    private val handler = Handler(Looper.getMainLooper())

    /** Main thread only */
    fun show(
        activity: AppCompatActivity,
        message: RemoteAction.ShowMessage,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        dismiss()
        val dialog =
            AlertDialog
                .Builder(activity)
                .apply { message.title?.let { setTitle(it) } }
                .setMessage(message.text)
                .setPositiveButton(android.R.string.ok) { d, _ -> d.dismiss() }
                .create()
        try {
            dialog.show()
        } catch (ex: Exception) {
            Timber.w(ex, "Could not show the server message")
            return
        }
        current = dialog
        val timeout = (message.timeoutMs ?: DEFAULT_TIMEOUT_MS).coerceIn(1_000L, MAX_TIMEOUT_MS)
        handler.postDelayed({ if (current === dialog) dismiss() }, timeout)
    }

    private fun dismiss() {
        handler.removeCallbacksAndMessages(null)
        current?.let {
            try {
                it.dismiss()
            } catch (ex: Exception) {
                Timber.w(ex, "Could not close the server message")
            }
        }
        current = null
    }
}
