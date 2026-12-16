package uk.hamdigital

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class ExternalPttBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i("ExternalPtt", "收到广播 $action")
        // API 25 cannot identify the sender of a normal exported broadcast.
        // Keep the protected system keyguard path; use POC callbacks for PDC
        // hardware PTT, and never let a third-party app key the transmitter.
        if (action == ExternalPttBroadcasts.HYTERA_PTT_EVENT && Build.VERSION.SDK_INT < 33) {
            Log.w("ExternalPtt", "拒绝无发送方认证的厂商 PTT 广播")
            return
        }
        val hytera = ExternalPttBroadcasts.isHyteraPlatform() && ExternalPttBroadcasts.hyteraEvent(intent) != null
        if (!hytera && ExternalPttBroadcasts.typeOf(action) == null) return
        if (Build.VERSION.SDK_INT < 37 && !hytera) return
        // Keep the two foreground/service deliveries and the Binder edges in order.
        // The application's settings collector already configures ExternalPtt.
        if (hytera && ExternalPttBroadcasts.isPdc690()) {
            val down = ExternalPttBroadcasts.hyteraEvent(intent) == android.view.KeyEvent.ACTION_DOWN
            uk.hamdigital.hytera.Pdc690Keys.submit(down, broadcast = true)
            return
        }
        val senderPackage = if (Build.VERSION.SDK_INT >= 37) getSentFromPackage() else null
        val pending = goAsync()
        Thread({
            try {
                val app = context.applicationContext as? HamDigitalApp ?: return@Thread
                val configured = runBlocking { app.settings.flow.first() }
                ExternalPtt.configure(context, configured)
                val handled = ExternalPtt.handleBroadcast(context, intent, senderPackage)
                Log.i("ExternalPtt", "广播处理结果 action=$action handled=$handled")
            } catch (t: Throwable) {
                Log.w("ExternalPtt", "PTT 广播处理异常 action=$action", t)
            } finally {
                pending.finish()
            }
        }, "external-ptt-broadcast").start()
    }
}
