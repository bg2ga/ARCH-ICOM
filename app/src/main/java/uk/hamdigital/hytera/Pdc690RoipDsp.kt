package uk.hamdigital.hytera

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import java.lang.reflect.Array as ReflectArray

/** Controls the ENS RoIP entry in the DREAM 5504 network mode array. */
internal class Pdc690RoipDsp(private val context: Context) {
    private val property = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
    private fun prop(name: String) = property.invoke(null, name) as String

    init {
        check(Build.MODEL.equals("PDC690", true) && Build.VERSION.SDK_INT == 29)
        check(prop("ro.build.dream.version") == "V4.6.13.011.01.5504" && prop("ro.product.narrowband") == "ens")
    }

    private fun Any.query(name: String) = checkNotNull(javaClass.getMethod(name).invoke(this))
    private val dsp = checkNotNull(context.getSystemService("dsp_service"))
    private val ens = dsp.query("getEnsManager")
    private val roip = dsp.query("getCommonRoIPManager")
    private val pair = Class.forName("android.dsp.bean.CInt2Pracel")
    private val empty = ReflectArray.newInstance(pair, 0)
    private val setter = roip.javaClass.getMethod(
        "HRCPP_RoIP_Set_ROIPSwitch", Integer.TYPE, Integer.TYPE, empty.javaClass, Integer.TYPE, empty.javaClass
    )

    fun read(): RoipLease.State? = runCatching {
        RoipLease.State(
            mode = ens.query("getCurrentMode") as Int,
            feature = roip.query("getRoIPNetworkSwitch") as Int,
            enabled = roip.query("ENS_T_Get_ROIPSwitchStatus") as Int,
            mirror = Settings.System.getInt(context.contentResolver, "enable_roip", -1),
            auto = ens.query("HRCPP_ENS_Get_ModeAutoSwitch") as Int,
            idle = prop("sys.drm.prop.current.call.type") == "none" &&
                prop("sys.drm.prop.emg.alarm.incall") == "false" &&
                context.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_NORMAL &&
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, -1) == 0
        )
    }.getOrNull()

    fun set(enabled: Int): Boolean {
        require(enabled in 0..1)
        val modes = ReflectArray.newInstance(pair, 1)
        ReflectArray.set(modes, 0, pair.getConstructor(Integer.TYPE, Integer.TYPE).newInstance(1, enabled))
        val before = read() ?: return false
        if (!before.writable || before.enabled == enabled) return false
        // Release always targets the ENS_T slot, even after leaving trunking mode.
        if (enabled == 0 && (before.mode != 1 || before.mirror != 1)) return false
        setter.invoke(roip, 1, 0, empty, 1, modes)
        return true
    }
}
