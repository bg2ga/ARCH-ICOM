package uk.hamdigital.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** A satellite entry with a current TLE and the usual amateur transponder frequencies. */
data class SatelliteInfo(
    val name: String,
    val catalogNumber: String,
    val line1: String,
    val line2: String,
    val downlinkHz: Long,
    val uplinkHz: Long,
    val linearTransponder: Boolean = false,
    val uplinkToneTenths: Int = 0,
)

/** Curated amateur-satellite catalogue, with CelesTrak fallback TLEs bundled in the app. */
object SatelliteCatalog {
    private const val PREFS = "satellite_catalog"
    private const val KEY_TLE = "tle_text"
    private const val KEY_UPDATED = "updated_at"
    private const val CELESTRAK = "https://celestrak.org/NORAD/elements/gp.php?GROUP=amateur&FORMAT=tle"

    val defaults = listOf(
        SatelliteInfo(
            "ISS (ZARYA)", "25544",
            "1 25544U 98067A   26336.03855818  .00005736  00000+0  10958-3 0  9994",
            "2 25544  51.6312 189.4115 0007380  86.5380 273.6453 15.49681516597778",
            145_800_000L, 145_990_000L,
        ),
        SatelliteInfo(
            "SO-50", "27607",
            "1 27607U 02058C   26335.70700217  .00000580  00000+0  86273-4 0  9992",
            "2 27607  64.5525 330.5621 0066510 231.4343 128.0793 14.83374709289307",
            436_795_000L, 145_850_000L, uplinkToneTenths = 670,
        ),
        SatelliteInfo(
            "AO-91 (FOX-1B)", "43017",
            "1 43017U 17073E   26336.09976297  .00005578  00000+0  23107-3 0  9992",
            "2 43017  97.4436 199.8841 0145669 107.3258 254.3969 15.15049073490799",
            145_960_000L, 435_250_000L, uplinkToneTenths = 670,
        ),
        SatelliteInfo(
            "FO-29 (JAS-2)", "24278",
            "1 24278U 96046B   26335.77119033  .00000015  00000+0  50294-4 0  9997",
            "2 24278  98.5093 161.6202 0350229  21.6419 339.9117 13.53281626495830",
            435_800_000L, 145_900_000L, linearTransponder = true,
        ),
        SatelliteInfo(
            "RS-44", "44909",
            "1 44909U 19096E   26335.46690300  .00000019  00000+0  24686-4 0  9997",
            "2 44909  82.5221 228.5385 0218411 113.1334 249.2945 12.79750294323744",
            435_610_000L, 145_935_000L, linearTransponder = true,
        ),
        SatelliteInfo(
            "AO-7", "07530",
            "1 07530U 74089B   26336.27754841 -.00000039  00000+0  46971-4 0  9994",
            "2 07530 101.9859 351.2481 0012300 169.6389 255.7151 12.53700807381586",
            145_950_000L, 432_125_000L, linearTransponder = true,
        ),
        SatelliteInfo(
            "AO-27", "22825",
            "1 22825U 93061C   26335.60524136  .00000034  00000+0  29960-4 0  9990",
            "2 22825  98.6697  42.7874 0007796 336.0514  24.0305 14.30978208730948",
            436_795_000L, 145_850_000L, uplinkToneTenths = 670,
        ),
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context): List<SatelliteInfo> {
        val p = prefs(ctx)
        val raw = p.getString(KEY_TLE, "").orEmpty()
        if (raw.isBlank()) return defaults
        val parsed = parse(raw)
        return defaults.map { base ->
            val fresh = parsed[base.catalogNumber] ?: return@map base
            base.copy(name = fresh.first.ifBlank { base.name }, line1 = fresh.second, line2 = fresh.third)
        }
    }

    fun lastUpdated(ctx: Context): Long = prefs(ctx).getLong(KEY_UPDATED, 0L)

    suspend fun refresh(ctx: Context): Int = withContext(Dispatchers.IO) {
        val connection = (URL(CELESTRAK).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "ARCH-ICOM-Advanced satellite catalogue")
        }
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            val count = save(ctx, raw)
            if (count == 0) error("星历格式无有效卫星")
            count
        } finally {
            connection.disconnect()
        }
    }

    fun save(ctx: Context, raw: String): Int {
        val parsed = parse(raw)
        if (parsed.isEmpty()) return 0
        val known = parsed.keys.count { id -> defaults.any { it.catalogNumber == id } }
        prefs(ctx).edit().putString(KEY_TLE, raw).putLong(KEY_UPDATED, System.currentTimeMillis()).apply()
        return known
    }

    private fun parse(raw: String): Map<String, Triple<String, String, String>> {
        val lines = raw.lines()
        val out = linkedMapOf<String, Triple<String, String, String>>()
        var i = 0
        while (i + 2 < lines.size) {
            val name = lines[i].trim()
            val l1 = lines[i + 1].trimEnd()
            val l2 = lines[i + 2].trimEnd()
            if (name.isNotBlank() && l1.startsWith("1 ") && l2.startsWith("2 ") && l1.length >= 7) {
                out[l1.substring(2, 7).trim()] = Triple(name, l1, l2)
                i += 3
            } else {
                i++
            }
        }
        return out
    }
}
