package fr.aleph00.amidiag

import fr.aleph00.amidiag.capture.Trip
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

internal const val TOPIC = "domoticz/in"

internal enum class Sensor(val label: String) {
    SOC("Charge (%)"),
    ODOMETER("Odomètre (km)"),
    PACK("Tension pack (V)"),
    DISTANCE("Distance du trajet (km)"),
    DURATION("Durée enregistrée (s)"),
    ENERGY("Énergie nette (Wh)"),
    CONSUMPTION("Consommation (kWh/100 km)"),
    LAST("Dernière mesure (texte UTC)"),
    CELL_LOW("Minimum candidat (V)"),
    CELL_HIGH("Maximum candidat (V)"),
    GROUP_LOW("Groupe minimum candidat"),
    GROUP_HIGH("Groupe maximum candidat"),
    SPREAD("Écart candidat (mV)")
}

internal data class Reading(val value: String, val at: String, val trip: String) {
    fun json() = JSONObject().put("value", value).put("at", at).put("trip", trip)
    fun payload(idx: Int, publishedAt: Instant = Instant.now()) = JSONObject()
        .put("command", "udevice").put("idx", idx).put("nvalue", 0).put("svalue", value)
        .put("schema", 1).put("source", "vgate_can").put("observed_at", at)
        .put("published_at", publishedAt.toString()).put("session", trip).toString()

    companion object {
        fun read(j: JSONObject) = Reading(j.getString("value"), j.getString("at"), j.getString("trip"))
    }
}

internal fun Trip.readings(): Map<Sensor, Reading> = buildMap {
    fun putValue(sensor: Sensor, value: Any, at: Instant) {
        put(sensor, Reading(value.toString(), at.toString(), id))
    }
    val last = listOfNotNull(traction?.at, motion?.at, cells?.at).maxOrNull() ?: return@buildMap
    putValue(Sensor.LAST, last, last)
    putValue(Sensor.DURATION, seconds, last)
    traction?.let {
        putValue(Sensor.SOC, it.value.socPct, it.at)
        putValue(Sensor.PACK, "%.2f".format(Locale.ROOT, it.value.voltageV), it.at)
        energy?.let { e -> putValue(Sensor.ENERGY, "%.3f".format(Locale.ROOT, e.netWh), it.at) }
    }
    motion?.let {
        putValue(Sensor.ODOMETER, it.value.odometerKm, it.at)
        distanceKm?.let { km -> putValue(Sensor.DISTANCE, km, it.at) }
    }
    consumption?.let { putValue(Sensor.CONSUMPTION, "%.2f".format(Locale.ROOT, it), last) }
    cells?.let { (pair, at) ->
        putValue(Sensor.CELL_LOW, pair.low / 100.0, at)
        putValue(Sensor.CELL_HIGH, pair.high / 100.0, at)
        putValue(Sensor.GROUP_LOW, pair.lowGroup, at)
        putValue(Sensor.GROUP_HIGH, pair.highGroup, at)
        putValue(Sensor.SPREAD, (pair.high - pair.low) * 10, at)
    }
}

internal fun Trip.recap(): String {
    fun Double?.fmt(digits: Int = 1) = this?.let { "%.${digits}f".format(Locale.FRANCE, it) } ?: "—"
    val duration = "%02d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
    return listOfNotNull(
        "$duration   ·   ${distanceKm.fmt()} km",
        "Consommation estimée   ${consumption.fmt(2)} kWh/100 km",
        "Énergie nette   ${energy?.netWh.fmt()} Wh",
        energy?.let { "Énergie récupérée   ${it.recoveredWh.fmt(3)} Wh" },
        traction?.let { "Batterie   $startSoc % → ${it.value.socPct} %" },
        maxSpeed?.let { "Vitesse maximale   $it km/h" },
        minPack?.let { "Pack minimum   ${it.fmt(2)} V" },
        maxCurrent?.let { "Courant maximal   ${it.fmt()} A" },
        "Erreurs   $errors   ·   Rejets   $rejected   ·   Lacunes   ${energy?.gaps ?: 0}",
        if (errors > 0 || rejected > 0 || (energy?.gaps ?: 0) > 0) "Mesures potentiellement incomplètes" else null
    ).joinToString("\n")
}

internal data class Broker(
    val ssid: String, val ip: String, val port: Int, val tls: Boolean,
    val user: String, val password: String, val devices: Map<Sensor, Int>
) {
    init {
        require(ssid.isNotBlank() && ssid != "<unknown ssid>") { "Indiquer le nom exact du Wi-Fi domestique." }
        val octets = ip.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 && n.toString() == it } }
        require(octets.size == 4 && null !in octets && (octets[0] == 10 ||
            octets[0] == 192 && octets[1] == 168 || octets[0] == 172 && octets[1] in 16..31)) {
            "Saisir une adresse IPv4 privée du broker."
        }
        require(port in 1..65535) { "Port invalide." }
        require(password.isEmpty() || user.isNotBlank()) { "Indiquer aussi l’utilisateur MQTT." }
        require(devices.isNotEmpty() && devices.values.all { it > 0 } &&
            devices.values.distinct().size == devices.size) { "Renseigner au moins un IDX. Chaque IDX doit être positif et unique." }
    }
}
