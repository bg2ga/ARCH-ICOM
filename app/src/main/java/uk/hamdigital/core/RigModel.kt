package uk.hamdigital.core

/** One transmit-power limit for a receive band (for example IC-9700 23 cm). */
data class PowerLimit(val minHz: Long, val maxHz: Long, val maxW: Float)

/** Direct-network models covered by ARCH-ICOM海能达版. */
data class RigModel(
    val id: String,
    val displayName: String,
    val civAddress: Int,
    val hasLan: Boolean,
    val hasWifi: Boolean,
    val hasEthernet: Boolean,
    val receivers: Int,
    val minHz: Long,
    val maxHz: Long,
    val bandLabels: List<String>,
    val modeLabels: List<String>,
    val powerMeterMaxW: Float,
    val currentMeterMaxA: Float,
    val compMeterMaxDb: Float,
    val hasAtu: Boolean,
    val hasSatelliteMode: Boolean,
    val receivedRanges: List<LongRange> = listOf(minHz..maxHz),
    val txRanges: List<LongRange> = emptyList(),
    val atuMaxHz: Long = 0L,
    val powerLimits: List<PowerLimit> = emptyList(),
    val hasDualWatch: Boolean = false,
    val hasWfm: Boolean = false,
    val hasDstar: Boolean = false,
    val hasTone: Boolean = true,
    val hasDuplex: Boolean = true,
    val hasNotch: Boolean = true,
    val hasTbw: Boolean = true,
    val hasCompressor: Boolean = true,
    val hasMonitor: Boolean = true,
    val hasVfoB: Boolean = true,
    val hasIpPlus: Boolean = false,
    val hasNoiseReduction: Boolean = true,
) {
    fun maxPowerW(hz: Long): Float =
        powerLimits.firstOrNull { hz >= it.minHz && hz <= it.maxHz }?.maxW ?: powerMeterMaxW

    fun canReceive(hz: Long): Boolean = receivedRanges.any { hz in it }

    fun canTransmit(hz: Long, mode: String = ""): Boolean {
        if (mode == "WFM" || mode == "DD") return false
        return txRanges.any { hz in it }
    }

    fun atuAvailable(hz: Long, mode: String = ""): Boolean =
        hasAtu && canTransmit(hz, mode) && hz >= 1_800_000L && (atuMaxHz <= 0L || hz <= atuMaxHz)

    fun modeAvailable(label: String): Boolean = label in modeLabels
}

object RigModels {
    const val AUTO = "auto"

    val IC705 = RigModel(
        id = "ic705",
        displayName = "IC-705",
        civAddress = 0xA4,
        hasLan = true,
        hasWifi = true,
        hasEthernet = false,
        receivers = 1,
        minHz = 30_000L,
        maxHz = 470_000_000L,
        bandLabels = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "广播", "航空", "2m", "70cm"),
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "RTTY-R", "WFM", "USB-D", "LSB-D", "AM-D", "FM-D", "DV"),
        receivedRanges = listOf(30_000L..199_999_999L, 400_000_000L..470_000_000L),
        txRanges = listOf(
            1_800_000L..1_999_999L, 3_500_000L..3_999_999L, 5_255_000L..5_405_000L,
            7_000_000L..7_300_000L, 10_100_000L..10_150_000L, 14_000_000L..14_350_000L,
            18_068_000L..18_168_000L, 21_000_000L..21_450_000L, 24_890_000L..24_990_000L,
            28_000_000L..29_700_000L, 50_000_000L..54_000_000L,
            144_000_000L..148_000_000L, 430_000_000L..450_000_000L,
        ),
        powerMeterMaxW = 12f,
        currentMeterMaxA = 4f,
        compMeterMaxDb = 30f,
        hasAtu = true,
        hasSatelliteMode = false,
        atuMaxHz = 54_000_000L,
        powerLimits = listOf(PowerLimit(30_000L, 470_000_000L, 10f)),
        hasWfm = true,
        hasDstar = true,
    )

    val IC7300MK2 = RigModel(
        id = "ic7300mk2",
        displayName = "IC-7300MK2",
        civAddress = 0xB6,
        hasLan = true,
        hasWifi = false,
        hasEthernet = true,
        receivers = 1,
        minHz = 30_000L,
        maxHz = 74_800_000L,
        bandLabels = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m"),
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "RTTY-R", "USB-D", "LSB-D", "AM-D", "FM-D"),
        receivedRanges = listOf(30_000L..74_800_000L),
        txRanges = listOf(
            1_800_000L..1_999_999L, 3_500_000L..3_999_999L, 5_255_000L..5_405_000L,
            7_000_000L..7_300_000L, 10_100_000L..10_150_000L, 14_000_000L..14_350_000L,
            18_068_000L..18_168_000L, 21_000_000L..21_450_000L, 24_890_000L..24_990_000L,
            28_000_000L..29_700_000L, 50_000_000L..54_000_000L,
        ),
        powerMeterMaxW = 120f,
        currentMeterMaxA = 25f,
        compMeterMaxDb = 30f,
        hasAtu = true,
        hasSatelliteMode = false,
        atuMaxHz = 54_000_000L,
        powerLimits = listOf(PowerLimit(30_000L, 74_800_000L, 100f)),
    )

    val IC9700 = RigModel(
        id = "ic9700",
        displayName = "IC-9700",
        civAddress = 0xA2,
        hasLan = true,
        hasWifi = false,
        hasEthernet = true,
        receivers = 2,
        minHz = 144_000_000L,
        maxHz = 1_300_000_000L,
        bandLabels = listOf("2m", "70cm", "23cm/1.2G"),
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "RTTY-R", "USB-D", "LSB-D", "AM-D", "FM-D", "DV", "DD"),
        receivedRanges = listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L, 1_240_000_000L..1_300_000_000L),
        txRanges = listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L, 1_240_000_000L..1_300_000_000L),
        powerMeterMaxW = 120f,
        currentMeterMaxA = 20f,
        compMeterMaxDb = 25.5f,
        hasAtu = false,
        hasSatelliteMode = true,
        powerLimits = listOf(
            PowerLimit(144_000_000L, 148_000_000L, 100f),
            PowerLimit(430_000_000L, 450_000_000L, 75f),
            PowerLimit(1_240_000_000L, 1_300_000_000L, 10f),
        ),
        hasDualWatch = true,
        hasDstar = true,
        hasIpPlus = true,
    )

    /** IC-7300 original has no built-in LAN; this object is only used for USB/local paths. */
    val IC7300 = RigModel(
        id = "ic7300",
        displayName = "IC-7300",
        civAddress = 0x94,
        hasLan = false,
        hasWifi = false,
        hasEthernet = false,
        receivers = 1,
        minHz = 30_000L,
        maxHz = 74_800_000L,
        bandLabels = IC7300MK2.bandLabels,
        modeLabels = IC7300MK2.modeLabels,
        receivedRanges = IC7300MK2.receivedRanges,
        txRanges = IC7300MK2.txRanges,
        powerMeterMaxW = 120f,
        currentMeterMaxA = 25f,
        compMeterMaxDb = 30f,
        hasAtu = true,
        hasSatelliteMode = false,
        atuMaxHz = 54_000_000L,
        powerLimits = listOf(PowerLimit(30_000L, 74_800_000L, 100f)),
    )

    /** IC-7300 is selectable for USB or an external LAN gateway, but has no built-in network port. */
    val selectableNetwork = listOf(IC705, IC7300MK2, IC9700, IC7300)
    val all = listOf(IC705, IC7300MK2, IC9700, IC7300)

    fun byId(id: String): RigModel? = all.firstOrNull { it.id == id }
    fun byCivAddress(address: Int): RigModel? = all.firstOrNull { it.civAddress == (address and 0xFF) }
    fun displayName(id: String): String = if (id == AUTO) "自动识别" else byId(id)?.displayName ?: "未知机型"
}
