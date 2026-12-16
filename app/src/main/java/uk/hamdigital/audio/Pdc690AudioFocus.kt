package uk.hamdigital.audio

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.ExternalPttBroadcasts

/** One instance per granted request. All changes are serialized by Pdc690AudioFocus. */
internal class Pdc690FocusState {
    var held = true
        private set
    private var ended = false
    private var borrower: (() -> Unit)? = null
    val borrowed get() = borrower != null

    fun borrow(stop: () -> Unit): Boolean {
        if (!held || borrower != null) return false
        borrower = stop
        return true
    }

    fun finish(stop: () -> Unit): Boolean {
        if (borrower !== stop) return false
        borrower = null
        return true
    }

    fun gain() {
        if (!ended) held = true
    }

    // DREAM can generate a transient loss itself when it changes call state.
    // Only a permanent loss or a phone call cancels an already borrowed session.
    fun lose(permanent: Boolean, phone: Boolean): (() -> Unit)? {
        held = false
        if (permanent) ended = true
        if (!permanent && !phone) return null
        return borrower.also { borrower = null }
    }
}

internal object Pdc690AudioFocus {
    val status = MutableStateFlow("未申请独占音频焦点")
    private var current: Pdc690FocusState? = null
    private var abandon: (() -> Unit)? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Synchronized
    fun acquire(app: Application) {
        if (Build.VERSION.SDK_INT < 29 || !ExternalPttBroadcasts.isPdc690() || current != null) return
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        val state = Pdc690FocusState()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener({ change -> changed(state, change) }, main)
            .build()
        if (phoneCall() || runCatching { audio.requestAudioFocus(request) }.getOrNull() !=
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            status.value = "系统未授予独占音频焦点"
            return
        }
        current = state
        abandon = { audio.abandonAudioFocusRequest(request) }
        status.value = "已获得独占音频焦点"
    }

    private fun changed(state: Pdc690FocusState, change: Int) {
        val stop = synchronized(this) {
            if (state !== current) return
            if (change == AudioManager.AUDIOFOCUS_GAIN) {
                state.gain()
                if (state.held) status.value = "已获得独占音频焦点"
                return
            }
            val permanent = change == AudioManager.AUDIOFOCUS_LOSS
            if (permanent) {
                // No more GAIN will be delivered. A future foreground entry may request again.
                current = null
                abandon = null
            }
            status.value = if (permanent) "已失去独占音频焦点" else "已暂时让出音频焦点，等待系统恢复"
            state.lose(permanent, phoneCall())?.also { main.removeCallbacks(checkPhone) }
        }
        // Never take Transmitter's lock while holding the focus lock.
        stop?.invoke()
    }

    private fun phoneCall() = uk.hamdigital.core.TxSafety.inCommunicationMode()

    // Android 10 has no AudioManager.OnModeChangedListener. A telephone call can
    // enter MODE_IN_CALL after a transient focus loss, so watch only during TX.
    private val checkPhone = object : Runnable {
        override fun run() {
            val stop = synchronized(this@Pdc690AudioFocus) {
                val state = current ?: return
                if (!state.borrowed) return
                if (!phoneCall()) {
                    main.postDelayed(this, 250L)
                    return
                }
                status.value = "正在通话，已让出音频焦点"
                state.lose(permanent = false, phone = true)
            }
            stop?.invoke()
        }
    }

    @Synchronized
    fun borrow(stop: () -> Unit): Boolean {
        val state = current ?: return false
        if (phoneCall() || !state.borrow(stop)) return false
        main.postDelayed(checkPhone, 250L)
        return true
    }

    @Synchronized
    fun finish(stop: () -> Unit) {
        if (current?.finish(stop) == true) main.removeCallbacks(checkPhone)
    }

    fun release() {
        val stop = synchronized(this) {
            val state = current ?: return
            current = null
            main.removeCallbacks(checkPhone)
            runCatching { abandon?.invoke() }
            abandon = null
            status.value = "已释放独占音频焦点"
            state.lose(permanent = true, phone = false)
        }
        stop?.invoke()
    }
}
