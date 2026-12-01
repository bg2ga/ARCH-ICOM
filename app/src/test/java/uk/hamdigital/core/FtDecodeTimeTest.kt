package uk.hamdigital.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FtDecodeTimeTest {
    @Test fun decodeTimestampUsesBeijingTime() {
        val d = FtDecode(
            slotMs = Instant.parse("2026-11-29T12:34:56Z").toEpochMilli(),
            snr = -10, dt = 0f, freq = 1500, text = "CQ TEST", to = "CQ", from = "TEST",
            grid = "", km = null, cq = true, toMe = false,
        )
        assertEquals("203456", d.bjc)
    }
}
