package fr.aleph00.amidiag

import fr.aleph00.amidiag.can.Traction
import fr.aleph00.amidiag.capture.Observed
import fr.aleph00.amidiag.capture.Trip
import java.time.Instant
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.*
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.test.*

/** Integration test restricted to a temporary localhost listener, with synthetic data. */
class MosquittoTest {
    @Test(timeout = 30000) fun retryAfterRefusalAndWaitForBrokerAck() {
        var box = Outbox()
        var starts = 0
        val at = Instant.parse("2026-01-01T10:00:00Z")
        val trip = Trip("a", 30, null, null, 0, Observed(Traction(0.0, 50.0, 0), at),
            null, null, 0, 50.0, 0.0, 0, 0)
        box.save(trip)
        withTestBroker(before = { cfg, sockets ->
            assertFails { publish(cfg, { starts++; box.begin(cfg.devices) }, sockets, { true }, box::acknowledge) }
            assertEquals(0, starts)
        }) { cfg, onlyLocal ->
            val devices = cfg.devices
            fun attempt(stopAfterFirstAck: Boolean = false) {
                var allowed = true
                publish(cfg, { starts++; box.begin(devices) }, onlyLocal, { allowed }) { sensor, idx, reading ->
                    box.acknowledge(sensor, idx, reading)
                    if (stopAfterFirstAck) allowed = false
                }
            }
            assertTrue(box.hasPending(devices))
            val subscriber = MqttClient("tcp://127.0.0.1:${cfg.port}", "ami-tests", MemoryPersistence())
            subscriber.connect()
            try {
                val received = LinkedBlockingQueue<Pair<Int, String>>()
                subscriber.subscribe("domoticz/in", 1) { _, msg -> received.add(msg.qos to msg.toString()) }
                subscriber.subscribe("domoticz", 1) { _, _ -> received.add(-1 to "Ancien topic") }
                box.save(trip.copy(id = "b"))
                // Simulate losing the authorized network immediately after the first real PUBACK.
                assertFailsWith<IllegalStateException> {
                    attempt(stopAfterFirstAck = true)
                }
                box = Outbox(JSONObject(box.toString()))
                assertTrue(box.hasPending(devices))
                val (qos, text) = assertNotNull(received.poll(3, TimeUnit.SECONDS))
                assertEquals(1, qos)
                assertEquals(123, JSONObject(text).getInt("idx"))
                assertEquals("0", JSONObject(text).getString("svalue"))
                assertEquals("b", JSONObject(text).getString("batch"))
                attempt()
                assertFalse(box.hasPending(devices))
                val count = JSONObject(assertNotNull(received.poll(3, TimeUnit.SECONDS)).second)
                assertEquals(124, count.getInt("idx"))
                assertEquals("2", count.getString("svalue"))
                box.resend(devices)
                attempt()
                assertFalse(box.hasPending(devices))
                val resent = assertNotNull(received.poll(3, TimeUnit.SECONDS))
                assertEquals(1, resent.first)
                assertEquals("2026-01-01T10:00:00Z", JSONObject(resent.second).getString("observed_at"))
                val resentCount = JSONObject(assertNotNull(received.poll(3, TimeUnit.SECONDS)).second)
                assertEquals("2", resentCount.getString("svalue"))
                subscriber.unsubscribe("domoticz/in")
                subscriber.subscribe("domoticz/in", 1) { _, msg -> received.add(msg.qos to msg.toString()) }
                assertNull(received.poll(300, TimeUnit.MILLISECONDS))
            } finally {
                subscriber.disconnect()
                subscriber.close()
            }
        }
    }
}

internal fun withTestBroker(
    before: (Broker, SocketFactory) -> Unit = { _, _ -> },
    run: (Broker, SocketFactory) -> Unit
) {
    val executable = File("/usr/sbin/mosquitto")
    assumeTrue(executable.canExecute())
    val loopback = InetAddress.getByName("127.0.0.1")
    val port = ServerSocket(0, 1, loopback).use { it.localPort }
    val onlyLocal = object : SocketFactory() {
        override fun createSocket() = object : Socket() {
            override fun connect(endpoint: SocketAddress, timeout: Int) =
                super.connect(InetSocketAddress(loopback, port), timeout)
        }
        override fun createSocket(a: String, p: Int): Socket = error("Unexpected")
        override fun createSocket(a: String, p: Int, b: InetAddress, q: Int): Socket = error("Unexpected")
        override fun createSocket(a: InetAddress, p: Int): Socket = error("Unexpected")
        override fun createSocket(a: InetAddress, p: Int, b: InetAddress, q: Int): Socket = error("Unexpected")
    }
    val devices = mapOf(Sensor.SOC to 123, Sensor.TRIPS to 124)
    val cfg = Broker("test", "192.168.10.1", port, false, "", "", devices)
    before(cfg, onlyLocal)
    val file = Files.createTempFile("amidiag-test", ".conf").toFile()
    file.writeText("listener $port 127.0.0.1\nallow_anonymous true\npersistence false\n")
    val broker = ProcessBuilder(executable.path, "-c", file.path).redirectErrorStream(true).start()
    try {
        val deadline = System.nanoTime() + 4_000_000_000
        while (runCatching { Socket(loopback, port).close() }.isFailure) {
            check(broker.isAlive && System.nanoTime() < deadline)
            Thread.sleep(25)
        }
        run(cfg, onlyLocal)
    } finally {
        broker.destroy()
        broker.waitFor(3, TimeUnit.SECONDS)
        file.delete()
    }
}
