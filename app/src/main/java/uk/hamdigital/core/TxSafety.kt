package uk.hamdigital.core

import android.content.Context
import android.media.AudioManager
import android.os.Build

object TxSafety {
    @Volatile private var appContext: Context? = null
    private var modeListener: AudioManager.OnModeChangedListener? = null

    fun configure(context: Context, onBlocked: () -> Unit) {
        val app = context.applicationContext
        appContext = app
        if (Build.VERSION.SDK_INT >= 31 && modeListener == null) {
            val manager = app.getSystemService(AudioManager::class.java) ?: return
            val listener = AudioManager.OnModeChangedListener { mode ->
                if (blocksMode(mode)) onBlocked()
            }
            manager.addOnModeChangedListener(app.mainExecutor, listener)
            modeListener = listener
        }
    }

    fun blocksMode(audioMode: Int): Boolean = audioMode == AudioManager.MODE_IN_CALL

    fun inCommunicationMode(): Boolean {
        val context = appContext ?: return true
        return blocksMode(context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL)
    }
}
