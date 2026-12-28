package fr.aleph00.amidiag.can

import fr.aleph00.amidiag.dashboard.*
import kotlin.test.*

class BatteryTest {
    private val t = Telemetry()
    @Test fun recordedPairAndIndependentAges() {
        t.accept("5C0 B6 C3 59 A3 90 28 11 1C", 10)
        val first = t.battery
        assertEquals(2.8961, first.cells[10]!!.volts, 0.0001)
        assertEquals(2.7615, first.cells[11]!!.volts, 0.0001)
        t.accept("5C0 B6 C3 59 63 90 28 11 04", 20)
        assertNull(first.cells[0])
        assertTrue(t.battery.cells[0]!!.fresh(2_500_000_020))
        assertFalse(t.battery.cells[11]!!.fresh(2_500_000_020))
        t.disconnect()
        assertEquals(Battery(), t.battery)
    }

    @Test fun probesAndCalibration() {
        t.accept("5C0 38 31 55 57 A0 BA AC 55", 1)
        assertEquals(5972, t.battery.probes[1]!!.raw)
        assertEquals(5973, t.battery.probes[2]!!.raw)
        assertEquals(4.28333, t.battery.probes[1]!!.celsius!!, 0.0001)
        assertNull(Channel(5998, 1).celsius)
        assertNull(Channel(3793, 1).celsius)
        assertEquals(28.0, Channel(3794, 1).celsius)
    }

    @Test fun unsupportedCombinationsAndAllBanks() {
        for (frame in listOf("FF 00 00 00 00", "23 00 00 00 00", "63 00 00 00 08"))
            t.accept("5C0 00 00 00 $frame", 1)
        assertEquals(Battery(), t.battery)
        for (bank in listOf("63","A3")) for (mux in listOf("00","10","18","48","50","58"))
            t.accept("5C0 00 00 00 $bank 00 00 00 $mux", 2)
        assertTrue(t.battery.cells.all { it != null })
        assertTrue(t.battery.probes.all { it != null })
    }

    @Test fun bcdDateAndRawLimits() {
        t.accept("590 09 03 21 22 12 26 91 00", 2)
        assertEquals("2026-12-22", t.battery.pages[0x91]!!.value.date.toString())
        for (day in listOf("31", "1A", "00")) {
            t.accept("590 09 03 21 $day 02 26 91 00", 3)
            assertNull(t.battery.pages[0x91]!!.value.date)
        }
        t.accept("591 69 00 08 01 00 00 00 00", 4)
        assertEquals(ChargerCandidate(105,264), t.charger!!.value)
        t.accept("582 FF FF 00 00 00 00 4B 00", 5)
        assertEquals(75, t.remaining!!.value.health)
        t.accept("STOPPED", 6)
        assertTrue(t.battery.pages.isEmpty())
    }

    @Test fun rangeToReserve() {
        val settings = RangeSettings()
        assertNull(settings.km(null, 50.0))
        assertEquals(0, settings.km(10, null))
        assertEquals(0, settings.km(0, -40.0))
        assertEquals(19, settings.km(50, 80.0))
        for (rate in listOf(null, 0.0, -80.0, Double.NaN)) assertNull(settings.km(80, rate))
        assertFails { RangeSettings(Double.NaN, 20) }
    }

    @Test fun slidingConsumptionAndGaps() {
        val window = ConsumptionWindow()
        window.add(0, 0.0, 0.0)
        window.add(1_000_000_000, 0.0, 1.0)
        assertNull(window.whPerKm)
        for (s in 2..901) window.add(s * 1_000_000_000L, 10.0, 901.0)
        assertEquals(90.0, window.whPerKm)
        window.add(902_000_000_000, 10.1, 900.0)
        assertEquals(-10.0, window.whPerKm)
        window.add(906_000_000_000, 10.2, 902.0)
        assertNull(window.whPerKm)
    }
}
