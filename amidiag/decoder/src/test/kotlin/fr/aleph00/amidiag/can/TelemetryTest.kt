package fr.aleph00.amidiag.can

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val OUT = "580 EC FF 88 13 00 32 00 00" // +2 A, +100 W
private const val IN = "580 0A 00 A0 0F 00 32 00 00" // -1 A, -40 W
private const val ZERO = "580 00 00 88 13 00 00 00 00"
private const val STILL = "581 00 00 00 00 00 00 00 00"
private const val CELL = "593 9A 01 10 68 06 A0 20 00"

class TelemetryTest {
    private val session = Telemetry()
    private fun near(expected: Double, actual: Double) = assertEquals(expected, actual, 1e-12)

    @Test fun independentFreshnessAndLegitimateZeros() {
        assertNull(session.motion)
        assertNull(session.traction)
        session.accept(STILL, 100)
        session.accept(CELL, 101)
        session.accept(ZERO, 102)
        session.accept("581 FF", 103)
        val now = 2_500_000_100L
        val motion = session.motion!!
        assertEquals(Motion(0.0, 0), motion.freshAt(now))
        assertNull(motion.freshAt(now + 1))
        assertEquals(2_500_000_001L, motion.ageNs(now + 1))
        assertNull(motion.freshAt(99))
        assertEquals(4.1, session.cell!!.freshAt(now + 1)?.volts)
        assertNull(session.cell!!.freshAt(now + 2))
        assertEquals(Traction(0.0, 50.0, 0), session.traction!!.freshAt(102))
        assertNull(session.traction!!.freshAt(104, maxAgeNs = 1))
    }

    @Test fun halfSecondIncludedAndOtherIdsDoNotChangeIntegration() {
        session.accept(OUT, 0)
        session.accept(STILL, 100_000_000)
        session.accept(OUT, 500_000_000)
        near(50.0 / 3600, session.energy.dischargedWh)
        near(1.0 / 3600, session.energy.dischargedAh)
        near(0.0, session.energy.recoveredWh)
        assertEquals(0L, session.energy.gaps)
    }

    @Test fun differentCrossingsForCurrentAndPowerInBothDirections() {
        session.accept(OUT, 0)
        session.accept(IN, 210_000_000)
        session.accept(OUT, 420_000_000)
        // Each 210 ms splits at 150/60 ms for W, 140/70 ms for A.
        with(session.energy) {
            near(15.0 / 3600, dischargedWh)
            near(2.4 / 3600, recoveredWh)
            near(12.6 / 3600, netWh)
            near(0.28 / 3600, dischargedAh)
            near(0.07 / 3600, recoveredAh)
            near(0.21 / 3600, netAh)
        }
    }

    @Test fun recoveryAndZeroEndpoints() {
        session.accept(ZERO, 0)
        session.accept(IN, 100_000_000)
        session.accept(IN, 200_000_000)
        session.accept(ZERO, 300_000_000)
        near(-8.0 / 3600, session.energy.netWh)
        near(-0.2 / 3600, session.energy.netAh)
        near(0.0, session.energy.dischargedAh)
    }

    @Test fun invalidIntervalsCountOnceAndRebase() {
        session.accept(OUT, 0)
        session.accept(OUT, 500_000_001)
        session.accept(IN, 500_000_001)
        session.accept(IN, 500_000_000)
        assertEquals(Energy(gaps = 3), session.energy)
        session.accept(IN, 600_000_000)
        near(-4.0 / 3600, session.energy.netWh)
    }

    @Test fun reconnectPreservesTotalsWithoutBridging() {
        session.accept(OUT, 0)
        session.accept(OUT, 100_000_000)
        session.accept(STILL, 110_000_000)
        session.accept(CELL, 120_000_000)
        session.disconnect()
        assertNull(session.motion)
        assertNull(session.cell)
        assertNull(session.traction)
        session.accept(IN, 200_000_000)
        session.accept(IN, 300_000_000)
        near(6.0 / 3600, session.energy.netWh)
        near(0.1 / 3600, session.energy.netAh)
    }

    @Test fun monitorInterruptionsAreExplicit() {
        for ((line, event) in mapOf(
            "BUFFER FULL" to ElmLine.MonitorEvent.BUFFER_FULL,
            "can error" to ElmLine.MonitorEvent.CAN_ERROR,
            "STOPPED" to ElmLine.MonitorEvent.STOPPED,
            ">" to ElmLine.MonitorEvent.PROMPT,
        )) {
            session.accept(OUT, 0)
            assertEquals(event, session.accept(line, 1))
            assertNull(session.traction)
        }
    }
}
