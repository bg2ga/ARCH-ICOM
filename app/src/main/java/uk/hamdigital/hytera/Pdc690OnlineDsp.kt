package uk.hamdigital.hytera

import android.content.Context
import android.os.Build

/** With both networks online, the service only reads their status. */
internal const val OBSERVE_NETWORKS = 4
internal fun networkPolicy(open: Boolean, enabled: Boolean, keepOnline: Boolean, pauseRoip: Boolean) = when {
    !open || !enabled -> 0
    keepOnline -> OBSERVE_NETWORKS
    pauseRoip -> 3
    else -> 1
}

/** DREAM RX drives the physical green LED. A silent PCM stream proves only transport liveness. */
internal class Pdc690Listening {
    var active = false
        private set
    private var ignoreThrough = -1L
    private var retryAt = 0L

    fun update(now: Long, since: Long, transmitting: Boolean, network: Boolean, frame: Long, output: Long,
               signal: Long, holdDuringSilence: Boolean = false, canEnter: () -> Boolean): Boolean {
        if (transmitting) ignoreThrough = now
        fun fresh(t: Long) = t >= since && t > ignoreThrough && now - t in 0L until 1_500L
        val audible = signal >= since && signal > ignoreThrough && now - signal in 0L until RX_HOLD_MS
        if (!network || transmitting || !fresh(frame) || !fresh(output) || (!holdDuringSilence && !audible)) {
            active = false
        } else if (!active && now >= retryAt) {
            active = canEnter()
            retryAt = if (active) 0 else now + 1_000L
        }
        return active
    }
}

private val dreamReader by lazy {
    Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
}

internal fun dreamProperty(name: String) = dreamReader.invoke(null, name) as String

/** Passive DREAM 5504 reads. No network, call setup, audio route or persistent setting commands. */
internal class Pdc690OnlineDsp(context: Context) {
    private fun prop(name: String) = dreamProperty(name)
    private fun Any.query(name: String) = checkNotNull(javaClass.getMethod(name).invoke(this))
    private fun Any.int(name: String) = runCatching { query(name) as Int }.getOrNull()
    private fun Any.field(name: String) = runCatching { javaClass.getField(name).getInt(this) }.getOrNull()

    init {
        check(Build.MODEL == "PDC690" && Build.VERSION.SDK_INT == 29)
        check(prop("ro.build.dream.version") == "V4.6.13.011.01.5504" && prop("ro.product.narrowband") == "ens")
    }

    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    fun idleForReception(): Boolean = runCatching {
        prop("sys.drm.prop.current.call.type") == "none" && prop("sys.drm.prop.emg.alarm.incall") == "false" &&
            prop("persist.sys.dsp.wb_call_status") == "0" && prop("persist.sys.dsp.nb_call_status") == "0" &&
            audio?.mode == android.media.AudioManager.MODE_NORMAL
    }.getOrDefault(false)

    private val dsp = checkNotNull(context.getSystemService("dsp_service"))
    private val common = dsp.query("getCommonManager")
    private val ens = dsp.query("getEnsManager")
    private val register = ens.query("getEnsTRegisterManager")
    private val roip = dsp.query("getCommonRoIPManager")
    private val accessories = dsp.query("getCommonAccManager")

    private val channels by lazy { ens.query("getEnsCChannelManager") }

    // Read the conventional radio's own cached selection. Never write a channel to undo a turn.
    fun conventionalChannel(): KnobChannel? = runCatching {
        when (common.int("getNBNetworkEnable")) {
            0 -> return KnobChannel.NotApplicable
            1 -> Unit
            else -> return null
        }
        when (ens.int("getCurrentMode")) {
            0 -> Unit
            1, 2 -> return KnobChannel.NotApplicable
            else -> return null
        }
        val info = channels.query("getCurrentZoneChannelInfo")
        if (info.query("isInvalid") == true) return null
        val zone = info.field("zoneNum") ?: return null
        val channel = info.field("channelNum") ?: return null
        if (zone > 0 && channel > 0) KnobChannel.Conventional(zone, channel) else null
    }.getOrNull()

    fun read(): OnlineDspState {
        val mode = ens.int("getCurrentMode")
        val speaker = runCatching { accessories.query("getAudioSpeakerStatus") }.getOrNull()
        val network = if (mode == 1) runCatching {
            register.query("getEnsTRegisterStatus").field("mInt1")
        }.getOrNull() else null
        return OnlineDspState(
            mode, common.int("getNBNetworkEnable"), network, roip.int("ENS_T_Get_ROIPSwitchStatus"),
            prop("sys.drm.roip.status").toBooleanStrictOrNull(),
            speaker?.field("mInt1"), speaker?.field("mInt2"),
        )
    }
}

/** A recent registration indication does not prove a usable site or group. */
internal data class OnlineDspState(
    val mode: Int?, val nb: Int?, val registration: Int?, val slot: Int?, val roip: Boolean?,
    val speaker: Int?, val speakerStatus: Int?,
) {
    val narrowbandLabel: String get() = when {
        nb == 0 -> "窄带已关闭"
        nb != 1 -> "窄带开关未知"
        mode == 0 -> "常规窄带已开启"
        mode != 1 -> "窄带已开启，模式待确认"
        registration == 0 -> "窄带注册中"
        registration == 1 -> "窄带已注册"
        registration == 2 -> "窄带注册失败"
        registration == 3 -> "窄带已开启，无网络"
        else -> "窄带注册状态未知"
    }

    val roipLabel: String get() = when {
        mode == 0 || mode == 2 -> "当前未使用数字集群"
        mode != 1 -> "集群模式未知"
        slot == 0 -> "ROIP 已关闭"
        slot != 1 || roip == null -> "ROIP 状态未知"
        roip -> "ROIP 系统报告在线"
        else -> "ROIP 未报告在线"
    }
}
