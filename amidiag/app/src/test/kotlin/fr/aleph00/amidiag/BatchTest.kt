package fr.aleph00.amidiag

import fr.aleph00.amidiag.can.*
import fr.aleph00.amidiag.capture.*
import org.json.JSONObject
import java.time.Instant
import kotlin.test.*

class BatchTest {
    private val devices = Sensor.entries.associateWith { it.ordinal + 1 }
    private val at = Instant.parse("2026-12-20T10:15:40Z")
    private val later = at.plusSeconds(86400)
    private val a = Trip("a", 100, 2.0, Energy(230.0, 30.0), 90,
        Observed(Traction(0.0, 48.5, 85), at), Observed(Motion(100.0, 0), at),
        CellStats(Observed(CellPair(310, 320, 7, 5), at)), 40, 42.0, 200.0, 0, 0)
    private val b = Trip("b", 410, 8.0, Energy(450.0, 50.0), 85,
        Observed(Traction(0.0, 47.0, 70), later), Observed(Motion(108.0, 0), later),
        CellStats(Observed(CellPair(340, 345, 3, 6), later)), 41, 43.0, 180.0, 0, 0)

    private fun Outbox.restart() = Outbox(JSONObject(toString()))

    @Test fun replacesCheckpointsAcrossRestartAndWeightsByDistance() {
        val box = Outbox()
        box.save(a.copy(seconds = 30, distanceKm = 0.4), partial = true)
        box.save(a, partial = true)
        val restored = box.restart()
        restored.save(a)
        restored.save(a)
        restored.save(b)
        val batch = restored.restart().begin(devices)
        fun check(sensor: Sensor, expected: String, source: Trip = b) {
            val r = batch.getValue(sensor)
            assertEquals(expected, r.value)
            assertEquals(source.id, r.trip)
            assertEquals(source.traction!!.at.toString(), r.at)
        }
        check(Sensor.TRIPS, "2")
        check(Sensor.DURATION, "510")
        check(Sensor.DISTANCE, "10.0")
        check(Sensor.ENERGY, "600.000")
        check(Sensor.RECOVERED, "80.000")
        check(Sensor.CONSUMPTION, "6.00")
        check(Sensor.SOC, "70")
        check(Sensor.ODOMETER, "108.0")
        check(Sensor.PACK, "47.00")
        check(Sensor.CELL_LOW, "3.1", a)
        check(Sensor.GROUP_LOW, "7", a)
        check(Sensor.CELL_HIGH, "3.45")
        check(Sensor.GROUP_HIGH, "6")
        check(Sensor.SPREAD, "100", a)
        assertFalse(JSONObject(batch.getValue(Sensor.ENERGY).payload(7)).getBoolean("incomplete"))
    }

    @Test fun incompleteAndDisjointInputsAreNeverZeroFilled() {
        val box = Outbox()
        box.save(a.copy(motion = null, distanceKm = null))
        box.save(b.copy(traction = null, energy = null), partial = true)
        val batch = box.restart().begin(devices)
        assertNull(batch[Sensor.CONSUMPTION])
        assertEquals("200.000", batch.getValue(Sensor.ENERGY).value)
        assertEquals("8.0", batch.getValue(Sensor.DISTANCE).value)
        assertEquals("a", batch.getValue(Sensor.SOC).trip)
        assertTrue(JSONObject(batch.getValue(Sensor.SOC).payload(1)).getBoolean("incomplete"))
        val zero = Outbox()
        zero.save(a.copy(distanceKm = 0.0))
        assertNull(zero.begin(devices)[Sensor.CONSUMPTION])
    }

    @Test fun pairedTotalsUseUnroundedValuesOnlyFromUsableTrips() {
        val box = Outbox()
        box.save(a.copy(energy = Energy(200.0), distanceKm = null))
        box.save(b.copy(energy = Energy(0.00499), distanceKm = 0.1))
        val batch = box.begin(devices)
        assertEquals("0.00", batch.getValue(Sensor.CONSUMPTION).value)
        assertEquals("200.005", batch.getValue(Sensor.ENERGY).value)
        assertTrue(batch.getValue(Sensor.ENERGY).incomplete)
    }

    @Test fun partialAckFreezesBatchUntilLastPlannedIdxThenSendsNext() {
        val targets = mapOf(Sensor.SOC to 7, Sensor.DISTANCE to 8)
        val box = Outbox()
        box.save(a)
        assertTrue(box.hasPending(targets))
        box.save(b)
        val first = box.begin(targets)
        assertEquals("10.0", first.getValue(Sensor.DISTANCE).value)
        box.acknowledge(Sensor.SOC, 7, first.getValue(Sensor.SOC))
        val restored = box.restart()
        restored.save(b.copy(id = "c"))
        restored.acknowledge(Sensor.DISTANCE, 99, first.getValue(Sensor.DISTANCE))
        assertEquals(first - Sensor.SOC, restored.begin(targets))
        restored.acknowledge(Sensor.DISTANCE, 8, first.getValue(Sensor.DISTANCE))
        val next = restored.restart()
        val second = next.begin(targets)
        assertEquals("8.0", second.getValue(Sensor.DISTANCE).value)
        next.acknowledge(Sensor.SOC, 7, first.getValue(Sensor.SOC))
        assertEquals(second, next.begin(targets))
        second.forEach { (s, r) -> next.acknowledge(s, targets.getValue(s), r) }
        val done = next.restart()
        assertFalse(done.hasPending(targets))
        done.resend(targets)
        assertEquals(second, done.restart().begin(targets))
    }

    @Test fun settingsCannotDiscardAnUnconfirmedIdx() {
        val box = Outbox()
        box.save(a)
        val targets = mapOf(Sensor.SOC to 7, Sensor.DISTANCE to 8)
        val first = box.begin(targets)
        box.acknowledge(Sensor.SOC, 7, first.getValue(Sensor.SOC))
        assertFailsWith<IllegalArgumentException> { box.resend(mapOf(Sensor.SOC to 7)) }
        assertFailsWith<IllegalArgumentException> { box.resend(mapOf(Sensor.DISTANCE to 9)) }
        assertEquals(first - Sensor.SOC, box.restart().begin(targets))
        box.resend(targets)
        assertEquals(first, box.restart().begin(targets))
    }

    @Test fun offlineForMultipleDaysKeepsBoundedStateAndResendsOriginalTotals() {
        var box = Outbox()
        repeat(100) {
            box.save(a.copy(id = "s$it", cells = null))
            box = box.restart()
        }
        assertTrue(box.toString().length < 8000)
        val values = box.begin(devices)
        assertEquals("100", values.getValue(Sensor.TRIPS).value)
        assertEquals("200.0", values.getValue(Sensor.DISTANCE).value)
        assertEquals("10.00", values.getValue(Sensor.CONSUMPTION).value)
        assertNull(values[Sensor.SPREAD])
        values.forEach { (key, r) -> box.acknowledge(key, devices.getValue(key), r) }
        box = box.restart()
        box.resend(devices)
        assertEquals(values, box.restart().begin(devices))
    }

    @Test fun checkpointsDoNotFreezeWhenNoIdxMatchesOrSettingsAreSaved() {
        val box = Outbox()
        val target = mapOf(Sensor.SPREAD to 100)
        box.save(a.copy(cells = null), partial = true)
        box.resend(target)
        assertFalse(box.hasPending(target))
        assertTrue(box.begin(target).isEmpty())
        box.save(a)
        val result = box.begin(target)
        assertEquals("100", result.getValue(Sensor.SPREAD).value)
        assertFalse(result.getValue(Sensor.SPREAD).incomplete)
    }

    @Test fun legacyPendingComesFirstWithoutInventedTripTotals() {
        val legacy = JSONObject()
            .put("SOC", Reading("90", at.toString(), "old").json().put("ack", true))
            .put("ODOMETER", Reading("98.0", at.toString(), "older").json())
        val box = Outbox(legacy)
        box.save(a)
        val restored = box.restart()
        val first = restored.begin(devices)
        assertEquals(setOf(Sensor.ODOMETER), first.keys)
        assertEquals("older", first.values.single().trip)
        restored.acknowledge(Sensor.ODOMETER, devices.getValue(Sensor.ODOMETER), first.values.single())
        assertEquals("1", restored.restart().begin(devices).getValue(Sensor.TRIPS).value)
    }
}
