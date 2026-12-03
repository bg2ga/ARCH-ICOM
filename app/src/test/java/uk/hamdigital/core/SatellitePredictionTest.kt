package uk.hamdigital.core

import org.junit.Assert.assertTrue
import org.junit.Test
import uk.me.g4dpz.satellite.GroundStationPosition
import uk.me.g4dpz.satellite.PassPredictor
import uk.me.g4dpz.satellite.TLE
import java.util.Date
import kotlin.math.abs

class SatellitePredictionTest {
    @Test fun bundledAmateurSatellitesProducePositionsAndDoppler() {
        val sat = SatelliteCatalog.defaults.first()
        val predictor = PassPredictor(
            TLE(arrayOf(sat.name, sat.line1, sat.line2)),
            GroundStationPosition(45.75, 126.65, 150.0),
        )
        val now = Date()
        val pos = predictor.getPositions(now, 1, 0, 1).first()
        assertTrue(pos.range > 0.0)
        val down = predictor.getDownlinkFreq(sat.downlinkHz, now)
        val up = predictor.getUplinkFreq(sat.uplinkHz, now)
        assertTrue(abs(down - sat.downlinkHz) < 10_000L)
        assertTrue(abs(up - sat.uplinkHz) < 10_000L)
    }

    @Test fun catalogIncludesBothVhfAndUhfSatelliteExamples() {
        assertTrue(SatelliteCatalog.defaults.any { it.uplinkHz in 144_000_000L..148_000_000L })
        assertTrue(SatelliteCatalog.defaults.any { it.downlinkHz in 430_000_000L..450_000_000L })
    }
}
