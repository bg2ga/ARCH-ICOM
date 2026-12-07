package uk.hamdigital

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors

class ExternalPttBroadcastReceiver : BroadcastReceiver() {
    companion object {
        private val worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "external-ptt-broadcast").apply { isDaemon = true }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == null || ExternalPttBroadcasts.typeOf(intent.action) == null) return
        val senderPackage = if (Build.VERSION.SDK_INT >= 34) runCatching { getSentFromPackage() }.getOrNull() else null
        val pending = goAsync()
        worker.execute {
            try {
                val app = context.applicationContext as? HamDigitalApp ?: return@execute
                val configured = runBlocking { app.settings.flow.first() }
                ExternalPtt.configure(context, configured)
                ExternalPtt.handleBroadcast(context, intent, senderPackage)
            } finally {
                pending.finish()
            }
        }
    }
}
