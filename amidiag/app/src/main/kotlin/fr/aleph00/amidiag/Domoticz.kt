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
    DISTANCE("Distance cumulée (km)"),
    DURATION("Durée enregistrée (s)"),
    ENERGY("Énergie nette (Wh)"),
    RECOVERED("Énergie récupérée (Wh)"),
    TRIPS("Nombre de trajets"),
    CONSUMPTION("Consommation (kWh/100 km)"),
    LAST("Dernière mesure (texte UTC)"),
    CELL_LOW("Minimum candidat (V)"),
    CELL_HIGH("Maximum candidat (V)"),
    GROUP_LOW("Groupe minimum candidat"),
    GROUP_HIGH("Groupe maximum candidat"),
    SPREAD("Écart maximal candidat (mV)")
}

internal data class Reading(
    val value: String, val at: String, val trip: String,
    val batch: String? = null, val incomplete: Boolean = false
) {
    fun json() = JSONObject().put("value", value).put("at", at).put("trip", trip)
        .put("batch", batch).put("incomplete", incomplete)
    fun payload(idx: Int, publishedAt: Instant = Instant.now()) = JSONObject()
        .put("command", "udevice").put("idx", idx).put("nvalue", 0).put("svalue", value)
        .put("schema", 1).put("source", "vgate_can").put("observed_at", at)
        .put("published_at", publishedAt.toString()).put("session", trip)
        .apply { if (batch != null) put("batch", batch).put("incomplete", incomplete) }.toString()

    companion object {
        fun read(j: JSONObject) = Reading(j.getString("value"), j.getString("at"), j.getString("trip"),
            j.opt("batch") as? String, j.optBoolean("incomplete"))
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
        require(privateIp(ip)) {
            "Saisir une adresse IPv4 privée du broker."
        }
        require(port in 1..65535) { "Port invalide." }
        require(password.isEmpty() || user.isNotBlank()) { "Indiquer aussi l’utilisateur MQTT." }
        require(devices.isNotEmpty() && devices.values.all { it > 0 } &&
            devices.values.distinct().size == devices.size) { "Renseigner au moins un IDX. Chaque IDX doit être positif et unique." }
    }
}

internal fun privateIp(ip: String): Boolean {
    val octets = ip.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 && n.toString() == it } }
    return octets.size == 4 && null !in octets && (octets[0] == 10 ||
        octets[0] == 192 && octets[1] == 168 || octets[0] == 172 && octets[1] in 16..31)
}
