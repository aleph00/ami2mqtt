package fr.aleph00.amidiag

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
        val devices = mapOf(Sensor.SOC to 123)
        val cfg = Broker("test", "192.168.10.1", port, false, "", "", devices)
        val box = Outbox()
        box.update(mapOf(Sensor.SOC to Reading("0", "2026-01-01T10:00:00Z", "test")))
        fun attempt() = publish(cfg, box.pending(devices), onlyLocal, { true }, box::acknowledge)
        assertFails { attempt() }
        assertEquals(1, box.pending(devices).size)
        val file = Files.createTempFile("amidiag-test", ".conf").toFile()
        file.writeText("listener $port 127.0.0.1\nallow_anonymous true\npersistence false\n")
        val broker = ProcessBuilder(executable.path, "-c", file.path).redirectErrorStream(true).start()
        try {
            val deadline = System.nanoTime() + 4_000_000_000
            while (runCatching { Socket(loopback, port).close() }.isFailure) {
                check(broker.isAlive && System.nanoTime() < deadline)
                Thread.sleep(25)
            }
            val subscriber = MqttClient("tcp://127.0.0.1:$port", "ami-tests", MemoryPersistence())
            subscriber.connect()
            try {
                val received = LinkedBlockingQueue<Pair<Int, String>>()
                subscriber.subscribe("domoticz/in", 1) { _, msg -> received.add(msg.qos to msg.toString()) }
                subscriber.subscribe("domoticz", 1) { _, _ -> received.add(-1 to "Ancien topic") }
                attempt()
                assertTrue(box.pending(devices).isEmpty())
                val (qos, text) = assertNotNull(received.poll(3, TimeUnit.SECONDS))
                assertEquals(1, qos)
                assertEquals(123, JSONObject(text).getInt("idx"))
                assertEquals("0", JSONObject(text).getString("svalue"))
                box.resend()
                attempt()
                assertTrue(box.pending(devices).isEmpty())
                val resent = assertNotNull(received.poll(3, TimeUnit.SECONDS))
                assertEquals(1, resent.first)
                assertEquals("2026-01-01T10:00:00Z", JSONObject(resent.second).getString("observed_at"))
                subscriber.unsubscribe("domoticz/in")
                subscriber.subscribe("domoticz/in", 1) { _, msg -> received.add(msg.qos to msg.toString()) }
                assertNull(received.poll(300, TimeUnit.MILLISECONDS))
            } finally {
                subscriber.disconnect()
                subscriber.close()
            }
        } finally {
            broker.destroy()
            broker.waitFor(3, TimeUnit.SECONDS)
            file.delete()
        }
    }
}
