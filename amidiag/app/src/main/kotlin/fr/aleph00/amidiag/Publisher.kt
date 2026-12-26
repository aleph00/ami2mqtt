package fr.aleph00.amidiag

import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.InetAddress
import java.net.Socket
import java.util.UUID
import javax.net.SocketFactory
import javax.net.ssl.SSLSocketFactory

/** Only the socket supplied by the selected Wi-Fi network may reach the broker. */
internal fun publish(
    config: Broker,
    begin: () -> Map<Sensor, Reading>,
    sockets: SocketFactory,
    allowed: () -> Boolean,
    acknowledged: (Sensor, Int, Reading) -> Unit
) {
    check(allowed())
    val protocol = if (config.tls) "ssl" else "tcp"
    val client = MqttClient("$protocol://${config.ip}:${config.port}",
        "ami-" + UUID.randomUUID().toString().take(16), MemoryPersistence())
    client.timeToWait = 12_000
    try {
        client.connect(MqttConnectOptions().apply {
            mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
            connectionTimeout = 7
            keepAliveInterval = 15
            socketFactory = sockets
            isHttpsHostnameVerificationEnabled = true
            if (config.user.isNotEmpty()) userName = config.user
            if (config.password.isNotEmpty()) password = config.password.toCharArray()
        })
        check(allowed())
        for ((sensor, reading) in begin()) {
            check(allowed())
            val idx = config.devices.getValue(sensor)
            val payload = reading.payload(idx)
            // Synchronous QoS 1 waits for PUBACK. Retaining a shared command would replay just one IDX.
            client.publish(TOPIC, payload.toByteArray(), 1, false)
            acknowledged(sensor, idx, reading)
        }
    } finally {
        runCatching { client.disconnectForcibly(500, 1000) }
        client.close(true)
    }
}

internal class WifiTls(private val bind: (Socket) -> Unit) : SSLSocketFactory() {
    private val factory = getDefault() as SSLSocketFactory
    override fun getDefaultCipherSuites() = factory.defaultCipherSuites
    override fun getSupportedCipherSuites() = factory.supportedCipherSuites
    override fun createSocket(): Socket = factory.createSocket().also {
        try { bind(it) } catch (e: Exception) { it.close(); throw e }
    }
    // Fail closed if a client tries to connect before binding.
    override fun createSocket(s: Socket, h: String, p: Int, close: Boolean): Socket = error("Unbound")
    override fun createSocket(h: String, p: Int): Socket = error("Unbound")
    override fun createSocket(h: String, p: Int, l: InetAddress, lp: Int): Socket = error("Unbound")
    override fun createSocket(a: InetAddress, p: Int): Socket = error("Unbound")
    override fun createSocket(a: InetAddress, p: Int, l: InetAddress, lp: Int): Socket = error("Unbound")
}

internal fun matchesSsid(reported: String?, expected: String): Boolean =
    expected.isNotBlank() && reported == "\"$expected\""

internal fun ssidProblem(reported: String?, expected: String): String? = when {
    matchesSsid(reported, expected) -> null
    reported == null || !reported.startsWith('"') || !reported.endsWith('"') ->
        "SSID inaccessible · vérifier la localisation et ses autorisations"
    matchesSsid(reported, expected.trim()) ->
        "Wi-Fi différent · vérifier les espaces au début ou à la fin du SSID enregistré"
    else -> "Wi-Fi différent · vérifier le nom exact du réseau et les majuscules"
}
