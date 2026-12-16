package uk.hamdigital.core

/** One transmit-power limit for a receive band (for example IC-9700 23 cm). */
data class PowerLimit(val minHz: Long, val maxHz: Long, val maxW: Float)

/** Radio models that support direct network connections in ARCH-ICOM. */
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
    val satelliteCapable: Boolean = false,
    val satelliteFullDuplex: Boolean = false,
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

    private val HF_BANDS = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m")
    private val HF_MODES = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "RTTY-R", "USB-D", "LSB-D", "AM-D", "FM-D")
    private val HF_TX_RANGES = listOf(
        1_800_000L..1_999_999L, 3_500_000L..3_999_999L, 5_255_000L..5_405_000L,
        7_000_000L..7_300_000L, 10_100_000L..10_150_000L, 14_000_000L..14_350_000L,
        18_068_000L..18_168_000L, 21_000_000L..21_450_000L, 24_890_000L..24_990_000L,
        28_000_000L..29_700_000L, 50_000_000L..54_000_000L,
    )

    private fun hfModel(
        id: String,
        displayName: String,
        civAddress: Int,
        hasLan: Boolean = false,
        bandLabels: List<String> = HF_BANDS,
        modeLabels: List<String> = HF_MODES,
        maxHz: Long = 74_800_000L,
        receivedRanges: List<LongRange> = listOf(30_000L..maxHz),
        txRanges: List<LongRange> = HF_TX_RANGES,
        powerMeterMaxW: Float = 100f,
        currentMeterMaxA: Float = 25f,
        powerLimits: List<PowerLimit> = listOf(PowerLimit(30_000L, maxHz, powerMeterMaxW)),
        receivers: Int = 1,
        hasAtu: Boolean = true,
        atuMaxHz: Long = 54_000_000L,
        hasDstar: Boolean = false,
        hasSatelliteMode: Boolean = false,
        satelliteCapable: Boolean = false,
        satelliteFullDuplex: Boolean = false,
        hasWfm: Boolean = false,
        hasDualWatch: Boolean = false,
    ) = RigModel(
        id = id, displayName = displayName, civAddress = civAddress,
        hasLan = hasLan, hasWifi = false, hasEthernet = hasLan,
        receivers = receivers, minHz = 30_000L, maxHz = maxHz,
        bandLabels = bandLabels, modeLabels = modeLabels,
        powerMeterMaxW = powerMeterMaxW, currentMeterMaxA = currentMeterMaxA, compMeterMaxDb = 30f,
        hasAtu = hasAtu, hasSatelliteMode = hasSatelliteMode, satelliteCapable = satelliteCapable,
        satelliteFullDuplex = satelliteFullDuplex, atuMaxHz = atuMaxHz,
        receivedRanges = receivedRanges, txRanges = txRanges, powerLimits = powerLimits,
        hasDualWatch = hasDualWatch, hasWfm = hasWfm, hasDstar = hasDstar,
    )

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
        satelliteCapable = true,
        satelliteFullDuplex = false,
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
        satelliteCapable = true,
        satelliteFullDuplex = true,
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

    val IC7100 = hfModel(
        "ic7100", "IC-7100", 0x88,
        bandLabels = HF_BANDS + listOf("2m", "70cm"),
        modeLabels = HF_MODES + "DV",
        receivedRanges = listOf(30_000L..74_800_000L, 144_000_000L..148_000_000L, 430_000_000L..450_000_000L),
        txRanges = HF_TX_RANGES + listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L),
        powerLimits = listOf(PowerLimit(30_000L, 74_800_000L, 100f), PowerLimit(144_000_000L, 148_000_000L, 50f), PowerLimit(430_000_000L, 450_000_000L, 50f)),
        hasDstar = true, satelliteCapable = true,
    )
    val IC7200 = hfModel("ic7200", "IC-7200", 0x76)
    val IC7410 = hfModel("ic7410", "IC-7410", 0x80)
    val IC7600 = hfModel("ic7600", "IC-7600", 0x7A)
    val IC7610 = hfModel("ic7610", "IC-7610", 0x98, hasLan = true, receivers = 2, hasDualWatch = true)
    val IC7700 = hfModel("ic7700", "IC-7700", 0x74, hasLan = true, powerMeterMaxW = 200f, currentMeterMaxA = 40f)
    val IC7760 = hfModel("ic7760", "IC-7760", 0xB2, hasLan = true, powerMeterMaxW = 200f, currentMeterMaxA = 40f)
    val IC7800 = hfModel("ic7800", "IC-7800", 0x6A, hasLan = true, powerMeterMaxW = 200f, currentMeterMaxA = 40f)
    val IC7850 = hfModel("ic7850", "IC-7850", 0x8E, hasLan = true, powerMeterMaxW = 200f, currentMeterMaxA = 40f)
    val IC7851 = hfModel("ic7851", "IC-7851", 0x8E, hasLan = true, powerMeterMaxW = 200f, currentMeterMaxA = 40f)
    val IC905 = RigModel(
        id = "ic905", displayName = "IC-905", civAddress = 0xAC,
        hasLan = true, hasWifi = false, hasEthernet = true, receivers = 1,
        minHz = 144_000_000L, maxHz = 10_500_000_000L,
        bandLabels = listOf("2m", "70cm", "23cm/1.2G", "2.4G", "5.6G", "10G"),
        modeLabels = listOf("FM", "WFM", "DV", "DD", "USB", "CW"),
        powerMeterMaxW = 10f, currentMeterMaxA = 10f, compMeterMaxDb = 30f,
        hasAtu = false, hasSatelliteMode = false, satelliteCapable = true, satelliteFullDuplex = false,
        receivedRanges = listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L, 1_240_000_000L..1_300_000_000L, 2_400_000_000L..2_500_000_000L, 5_650_000_000L..5_925_000_000L, 10_000_000_000L..10_500_000_000L),
        txRanges = listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L, 1_240_000_000L..1_300_000_000L, 2_400_000_000L..2_500_000_000L, 5_650_000_000L..5_925_000_000L, 10_000_000_000L..10_500_000_000L),
        powerLimits = listOf(PowerLimit(144_000_000L, 10_500_000_000L, 10f)),
        hasWfm = true, hasDstar = true,
    )
    val IC9100 = hfModel(
        "ic9100", "IC-9100", 0x7C,
        bandLabels = HF_BANDS + listOf("2m", "70cm"),
        modeLabels = HF_MODES + "DV",
        receivedRanges = listOf(30_000L..74_800_000L, 144_000_000L..148_000_000L, 430_000_000L..450_000_000L),
        txRanges = HF_TX_RANGES + listOf(144_000_000L..148_000_000L, 430_000_000L..450_000_000L),
        powerLimits = listOf(PowerLimit(30_000L, 74_800_000L, 100f), PowerLimit(144_000_000L, 148_000_000L, 50f), PowerLimit(430_000_000L, 450_000_000L, 50f)),
        hasDstar = true, hasSatelliteMode = true, satelliteCapable = true, satelliteFullDuplex = false,
    )

    val selectableNetwork = listOf(IC705, IC7100, IC7200, IC7300, IC7300MK2, IC7410, IC7600, IC7610, IC7700, IC7760, IC7800, IC7850, IC7851, IC905, IC9100, IC9700)
    val all = selectableNetwork

    fun byId(id: String): RigModel? = all.firstOrNull { it.id == id }
    fun requiresGateway(id: String): Boolean = byId(id)?.hasLan == false
    fun byCivAddress(address: Int): RigModel? = all.firstOrNull { it.civAddress == (address and 0xFF) }
    fun displayName(id: String): String = if (id == AUTO) "自动识别" else byId(id)?.displayName ?: "未知机型"
}
