package uk.hamdigital.core

/** Direct-network models covered by ARCH-ICOM. */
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
)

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
        maxHz = 1_300_000_000L,
        bandLabels = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "广播", "航空", "2m", "70cm"),
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "WFM", "USB-D", "LSB-D", "FM-D", "DV"),
        powerMeterMaxW = 12f,
        currentMeterMaxA = 4f,
        compMeterMaxDb = 30f,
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
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "USB-D", "LSB-D"),
        powerMeterMaxW = 120f,
        currentMeterMaxA = 25f,
        compMeterMaxDb = 30f,
    )

    val IC9700 = RigModel(
        id = "ic9700",
        displayName = "IC-9700",
        civAddress = 0xA2,
        hasLan = true,
        hasWifi = false,
        hasEthernet = true,
        receivers = 2,
        minHz = 30_000L,
        maxHz = 1_300_000_000L,
        bandLabels = listOf("2m", "70cm", "23cm"),
        modeLabels = listOf("USB", "LSB", "AM", "FM", "CW", "CW-R", "RTTY", "USB-D", "LSB-D", "FM-D", "DV"),
        powerMeterMaxW = 120f,
        currentMeterMaxA = 20f,
        compMeterMaxDb = 25.5f,
    )

    /** IC-7300 original has no built-in LAN; this object is only used for USB/local paths. */
    val IC7300 = RigModel(
        id = "ic7300",
        displayName = "IC-7300（仅USB）",
        civAddress = 0x94,
        hasLan = false,
        hasWifi = false,
        hasEthernet = false,
        receivers = 1,
        minHz = 30_000L,
        maxHz = 74_800_000L,
        bandLabels = IC7300MK2.bandLabels,
        modeLabels = IC7300MK2.modeLabels,
        powerMeterMaxW = 120f,
        currentMeterMaxA = 25f,
        compMeterMaxDb = 30f,
    )

    val selectableNetwork = listOf(IC705, IC7300MK2, IC9700)
    val all = listOf(IC705, IC7300MK2, IC9700, IC7300)

    fun byId(id: String): RigModel? = all.firstOrNull { it.id == id }
    fun byCivAddress(address: Int): RigModel? = all.firstOrNull { it.civAddress == (address and 0xFF) }
    fun displayName(id: String): String = if (id == AUTO) "自动识别" else byId(id)?.displayName ?: "未知机型"
}
