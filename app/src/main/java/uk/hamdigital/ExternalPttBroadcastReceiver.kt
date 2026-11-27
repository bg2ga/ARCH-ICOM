package uk.hamdigital

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class ExternalPttBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == null || ExternalPttBroadcasts.typeOf(intent.action) == null) return
        if (Build.VERSION.SDK_INT < 37) return
        val senderPackage = getSentFromPackage()
        val pending = goAsync()
        Thread({
            try {
                val app = context.applicationContext as? HamDigitalApp ?: return@Thread
                val configured = runBlocking { app.settings.flow.first() }
                ExternalPtt.configure(context, configured)
                ExternalPtt.handleBroadcast(context, intent, senderPackage)
            } finally {
                pending.finish()
            }
        }, "external-ptt-broadcast").start()
    }
}
