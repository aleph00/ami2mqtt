package fr.aleph00.amidiag

import fr.aleph00.amidiag.capture.Trip
import org.json.JSONObject

/**
 * CaptureService has one writer and one live session. Fold its last snapshot only
 * when a new session starts. Space stays bounded even with MQTT disabled.
 */
internal class Outbox(saved: JSONObject = JSONObject()) {
    private val state = if (saved.has("version")) {
        require(saved.getInt("version") == 2)
        saved
    } else {
        // v0.2.2 contains unrelated last observations, never a summable trip.
        JSONObject().put("version", 2).apply {
            if (saved.length() > 0) {
                put("legacy", saved)
                put("last", saved)
            }
        }
    }

    private val current get() = state.optJSONObject("current")?.let(Batch::read)
    private val active get() = state.optJSONObject("active")
    private val remaining get() = state.optJSONObject("remaining")

    private fun combined(): Batch? {
        val latest = current ?: return null
        return state.optJSONObject("previous")?.let { Batch.read(it).append(latest) } ?: latest
    }

    fun save(trip: Trip, partial: Boolean = false) {
        val snapshot = Batch.from(trip, partial) ?: return
        val old = current
        if (old != null && old.lastId != trip.id) state.put("previous", combined()!!.json())
        state.put("current", snapshot.json())
    }

    private fun legacy(devices: Map<Sensor, Int>): Map<Sensor, Int> {
        val old = state.optJSONObject("legacy") ?: return emptyMap()
        return devices.filterKeys { old.optJSONObject(it.name)?.optBoolean("ack") == false }
    }

    fun hasPending(devices: Map<Sensor, Int>): Boolean =
        active != null || legacy(devices).isNotEmpty() ||
            combined()?.readings()?.keys?.any { it in devices } == true

    private fun start(values: JSONObject, devices: Map<Sensor, Int>) {
        val targets = JSONObject()
        devices.forEach { (sensor, idx) -> if (values.has(sensor.name)) targets.put(sensor.name, idx) }
        check(targets.length() > 0)
        state.put("active", values).put("remaining", targets)
    }

    /** Called after connecting, before the first publish. Persist before returning to the sender. */
    fun begin(devices: Map<Sensor, Int>): Map<Sensor, Reading> {
        if (active == null) {
            val old = legacy(devices)
            if (old.isNotEmpty()) {
                start(state.getJSONObject("legacy"), old)
                state.remove("legacy")
            } else {
                val batch = combined()?.readings() ?: return emptyMap()
                if (batch.keys.none { it in devices }) return emptyMap()
                start(batch.json(), devices)
                state.remove("previous")
                state.remove("current")
            }
        }
        val targets = checkNotNull(remaining)
        val readings = checkNotNull(active).readings()
        return buildMap {
            for (sensor in Sensor.entries) if (targets.has(sensor.name)) {
                check(devices[sensor] == targets.getInt(sensor.name))
                put(sensor, readings.getValue(sensor))
            }
        }
    }

    fun acknowledge(sensor: Sensor, idx: Int, sent: Reading) {
        val targets = remaining ?: return
        if (targets.optInt(sensor.name) != idx) return
        val values = checkNotNull(active)
        if (Reading.read(values.getJSONObject(sensor.name)) != sent) return
        targets.remove(sensor.name)
        if (targets.length() == 0) {
            state.put("last", values)
            state.remove("active")
            state.remove("remaining")
        }
    }

    fun resend(devices: Map<Sensor, Int>) {
        // An open batch can still receive checkpoints. Never freeze it from settings.
        if (active == null && current != null) return
        remaining?.let { targets ->
            for (sensor in Sensor.entries) if (targets.has(sensor.name)) {
                val idx = targets.getInt(sensor.name)
                require(devices[sensor] == idx) {
                    "L’IDX $idx (« ${sensor.label} ») attend un acquittement. Garder cet IDX jusqu’à la fin de l’envoi."
                }
            }
        }
        val values = active ?: state.optJSONObject("last") ?: return
        if (devices.keys.none { values.has(it.name) }) return
        start(values, devices)
        state.remove("legacy")
    }

    override fun toString() = state.toString()
}
