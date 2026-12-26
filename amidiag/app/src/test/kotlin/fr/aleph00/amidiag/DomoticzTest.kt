package fr.aleph00.amidiag

import fr.aleph00.amidiag.can.*
import fr.aleph00.amidiag.capture.*
import org.json.JSONObject
import java.time.Instant
import kotlin.test.*

class DomoticzTest {
    private val at = Instant.parse("2026-12-20T10:15:40Z")
    private val devices = mapOf(Sensor.SOC to 1, Sensor.ODOMETER to 2)
    private val trip = Trip("s1", 1136, 8.1, Energy(694.74), 100,
        Observed(Traction(0.0, 47.34, 83), at), Observed(Motion(29956.2, 0), at.minusSeconds(1)),
        CellStats(Observed(CellPair(350,356,7,5), at.minusSeconds(3))), 47, 42.21, 224.0, 0, 0)

    @Test fun distinctTimestampsAndDomoticzTypes() {
        val values = Batch.from(trip)!!.readings()
        assertEquals("domoticz/in", TOPIC)
        assertEquals("8.58", values.getValue(Sensor.CONSUMPTION).value)
        assertEquals("60", values.getValue(Sensor.SPREAD).value)
        assertEquals(at.minusSeconds(1).toString(), values.getValue(Sensor.ODOMETER).at)
        val message = JSONObject(values.getValue(Sensor.SOC).payload(123, at.plusSeconds(50)))
        assertEquals("udevice", message["command"])
        assertEquals("83", message["svalue"])
        assertEquals(0, message["nvalue"])
        assertEquals(123, message["idx"])
        assertEquals(at.toString(), message["observed_at"])
        assertEquals(at.plusSeconds(50).toString(), message["published_at"])
        assertTrue("8,58" in trip.recap())
        assertTrue("00:18:56" in trip.recap())
    }

    @Test fun absentSignalsAreNotSent() {
        val values = Batch.from(trip.copy(traction = null, energy = null, cells = null))!!.readings()
        assertFalse(Sensor.SOC in values)
        assertFalse(Sensor.CELL_LOW in values)
        assertFalse(Sensor.CONSUMPTION in values)
    }

    @Test fun restartAfterPartialAcknowledgement() {
        val box = Outbox()
        box.save(trip)
        val old = box.begin(devices).getValue(Sensor.SOC)
        box.acknowledge(Sensor.SOC, 1, old)
        val reloaded = Outbox(JSONObject(box.toString()))
        assertEquals(setOf(Sensor.ODOMETER), reloaded.begin(devices).keys)
        reloaded.save(trip.copy(id="s2", motion=null, distanceKm=null))
        reloaded.acknowledge(Sensor.SOC, 1, old)
        val odometer = reloaded.begin(devices).getValue(Sensor.ODOMETER)
        assertEquals("s1", odometer.trip)
        reloaded.acknowledge(Sensor.ODOMETER, 2, odometer)
        assertEquals("s2", reloaded.begin(devices).getValue(Sensor.SOC).trip)
        assertNull(reloaded.begin(devices)[Sensor.ODOMETER])
    }

    @Test fun resendPreviouslyAcknowledgedValuesPreservesOriginalObservation() {
        val box = Outbox()
        box.save(trip)
        val original = box.begin(devices)
        original.forEach { (sensor, value) -> box.acknowledge(sensor, devices.getValue(sensor), value) }
        val restored = Outbox(JSONObject(box.toString()))
        assertTrue(restored.begin(devices).isEmpty())
        restored.resend(devices)
        assertEquals(original, Outbox(JSONObject(restored.toString())).begin(devices))
    }

    @Test fun whitespaceWarningNeverAuthorizesAnotherNetwork() {
        for (ssid in listOf(" Maison", "Maison ", " Maison ")) {
            assertFalse(matchesSsid("\"Maison\"", ssid))
            assertTrue("espaces" in assertNotNull(ssidProblem("\"Maison\"", ssid)))
            assertNull(ssidProblem("\"$ssid\"", ssid))
        }
        assertTrue("inaccessible" in assertNotNull(ssidProblem("<unknown ssid>", "Maison")))
        assertTrue("différent" in assertNotNull(ssidProblem("\"maison\"", "Maison")))
    }

    @Test fun rejectOtherNetworksOrInvalidDevices() {
        assertTrue(matchesSsid("\"Maison\"", "Maison"))
        assertFalse(matchesSsid("\"maison\"", "Maison"))
        assertFalse(matchesSsid("<unknown ssid>", "Maison"))
        assertFalse(matchesSsid(null, "Maison"))
        val valid = Broker("Maison", "192.168.1.1", 1883, false, "", "", devices)
        for (ip in listOf("127.0.0.1", "8.8.8.8", "192.168.001.001", "172.32.0.1", "10.0.0.256")) {
            assertFailsWith<IllegalArgumentException> { valid.copy(ip=ip) }
        }
        assertFailsWith<IllegalArgumentException> { valid.copy(devices=devices.mapValues { 1 }) }
    }
}
