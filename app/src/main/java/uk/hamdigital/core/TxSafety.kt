package uk.hamdigital.core

import android.content.Context
import android.media.AudioManager
import android.os.Build
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

object TxSafety {
    @Volatile private var appContext: Context? = null
    private var modeListener: Any? = null

    fun configure(context: Context, onBlocked: () -> Unit) {
        val app = context.applicationContext
        appContext = app
        if (Build.VERSION.SDK_INT >= 31 && modeListener == null) {
            runCatching {
                val manager = app.getSystemService(AudioManager::class.java) ?: return@runCatching
                val listenerClass = Class.forName("android.media.AudioManager\$OnModeChangedListener")
                val listener = Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { _, _, args ->
                    val mode = args?.firstOrNull() as? Int
                    if (mode != null && blocksMode(mode)) onBlocked()
                    null
                }
                AudioManager::class.java.getMethod("addOnModeChangedListener", Executor::class.java, listenerClass)
                    .invoke(manager, app.mainExecutor, listener)
                modeListener = listener
            }
        }
    }

    fun blocksMode(audioMode: Int): Boolean = audioMode == AudioManager.MODE_IN_CALL

    fun inCommunicationMode(): Boolean {
        val context = appContext ?: return true
        return blocksMode(context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL)
    }
}
