package fr.aleph00.amidiag.dashboard

import fr.aleph00.amidiag.can.Telemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CellGaugeTest {
    @Test fun exactBoundaries() {
        val scale = CellScale()
        assertEquals(Zone.RED, scale.zone(279))
        assertEquals(Zone.ORANGE, scale.zone(280))
        assertEquals(Zone.ORANGE, scale.zone(299))
        assertEquals(Zone.NEUTRAL, scale.zone(300))
    }

    @Test fun customScaleAndClampedCursor() {
        val scale = CellScale.parse(listOf(" 2 ", "2,75", "3.0", "4,00"))!!
        assertEquals(CellScale(200, 275, 300, 400), scale)
        assertEquals(Zone.ORANGE, scale.zone(275))
        assertEquals(Zone.NEUTRAL, scale.zone(300))
        assertEquals(0f, scale.position(190))
        assertEquals(0.5f, scale.position(300))
        assertEquals(1f, scale.position(430))
    }

    @Test fun rejectsAmbiguousOrUnorderedSettings() {
        for (invalid in listOf("", "2.801", "-1", "3e0", "NaN", "2,50", "2,90", "3")) {
            assertNull(CellScale.parse(listOf("2,50", invalid, "2,90", "4,20")))
        }
        assertNull(CellScale.parse(listOf("2", "3", "4", "4")))
        assertNull(CellScale.parse(listOf("2", "3", "4", "656")))
    }

    @Test fun onlyFreshAndVisibleDataCanMoveCursor() {
        val session = Telemetry()
        fun read(now: Long, connected: Boolean = true, filtered: Boolean = false) =
            cellReading(session.cell, now, connected, filtered)
        assertEquals(CellReading(CellStatus.WAITING), read(0))
        session.accept("593 9A 01 10 68 06 A0 20 00", 0)
        assertEquals(CellReading(CellStatus.CURRENT, 410), read(2_500_000_000))
        assertEquals(CellReading(CellStatus.STALE), read(2_500_000_001))
        assertEquals(CellReading(CellStatus.DISCONNECTED), read(1, connected = false))
        assertEquals(CellReading(CellStatus.EXCLUDED_58X), read(1, filtered = true))
    }
}
