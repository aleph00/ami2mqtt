package fr.aleph00.amidiag

import fr.aleph00.amidiag.capture.Trip
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

/** Unrounded totals. Each reading keeps the date and session of its last contributor. */
internal class Batch private constructor(
    private val values: Map<Sensor, Reading>,
    private val pairedWh: Double,
    private val pairedKm: Double,
    private val incomplete: Boolean
) {
    val lastId get() = values.getValue(Sensor.LAST).trip

    private fun number(key: Sensor) = values.getValue(key).value.toDouble()

    fun append(next: Batch): Batch {
        val merged = values.toMutableMap()
        for ((key, sample) in next.values) {
            val old = values[key]
            merged[key] = when {
                old == null -> sample
                key == Sensor.DURATION || key == Sensor.TRIPS ->
                    sample.copy(value = (old.value.toLong() + sample.value.toLong()).toString())
                key == Sensor.DISTANCE || key == Sensor.ENERGY || key == Sensor.RECOVERED ->
                    sample.copy(value = (old.value.toDouble() + sample.value.toDouble()).toString())
                key == Sensor.CELL_LOW || key == Sensor.GROUP_LOW ->
                    if (number(Sensor.CELL_LOW) <= next.number(Sensor.CELL_LOW)) old else sample
                key == Sensor.CELL_HIGH || key == Sensor.GROUP_HIGH ->
                    if (number(Sensor.CELL_HIGH) >= next.number(Sensor.CELL_HIGH)) old else sample
                key == Sensor.SPREAD && old.value.toInt() >= sample.value.toInt() -> old
                else -> sample
            }
        }
        return Batch(merged, pairedWh + next.pairedWh, pairedKm + next.pairedKm, incomplete || next.incomplete)
    }

    fun readings(): Map<Sensor, Reading> = values.mapValues { (sensor, sample) ->
        val value = when (sensor) {
            Sensor.DISTANCE -> "%.1f".format(Locale.ROOT, sample.value.toDouble())
            Sensor.ENERGY, Sensor.RECOVERED -> "%.3f".format(Locale.ROOT, sample.value.toDouble())
            Sensor.CONSUMPTION -> "%.2f".format(Locale.ROOT, pairedWh / (10 * pairedKm))
            else -> sample.value
        }
        sample.copy(value = value, batch = lastId, incomplete = incomplete)
    }

    fun json() = JSONObject().put("pairedWh", pairedWh).put("pairedKm", pairedKm)
        .put("incomplete", incomplete).put("values", values.json())

    companion object {
        fun read(data: JSONObject) = Batch(data.getJSONObject("values").readings(),
            data.getDouble("pairedWh"), data.getDouble("pairedKm"), data.getBoolean("incomplete"))

        fun from(trip: Trip, partial: Boolean = false): Batch? = with(trip) {
            val last = listOfNotNull(traction?.at, motion?.at, cells?.latest?.at).maxOrNull() ?: return null
            val samples = mutableMapOf<Sensor, Reading>()
            fun record(sensor: Sensor, value: Any, at: Instant) {
                samples[sensor] = Reading(value.toString(), at.toString(), id)
            }
            record(Sensor.LAST, last, last)
            record(Sensor.TRIPS, 1, last)
            record(Sensor.DURATION, seconds, last)
            traction?.let {
                record(Sensor.SOC, it.value.socPct, it.at)
                record(Sensor.PACK, "%.2f".format(Locale.ROOT, it.value.voltageV), it.at)
                energy?.let { e ->
                    record(Sensor.ENERGY, e.netWh, it.at)
                    record(Sensor.RECOVERED, e.recoveredWh, it.at)
                }
            }
            motion?.let {
                record(Sensor.ODOMETER, it.value.odometerKm, it.at)
                distanceKm?.let { km -> record(Sensor.DISTANCE, km, it.at) }
            }
            val powerAt = traction?.at
            val odoAt = motion?.at
            val km = distanceKm
            val wh = energy?.netWh
            var pairedKm = 0.0
            var pairedWh = 0.0
            if (km != null && km > 0 && wh != null && powerAt != null && odoAt != null) {
                pairedKm = km
                pairedWh = wh
                record(Sensor.CONSUMPTION, wh / (10 * km), maxOf(powerAt, odoAt))
            }
            cells?.lowest?.let { (pair, at) ->
                record(Sensor.CELL_LOW, pair.low / 100.0, at)
                record(Sensor.GROUP_LOW, pair.lowGroup, at)
            }
            cells?.highest?.let { (pair, at) ->
                record(Sensor.CELL_HIGH, pair.high / 100.0, at)
                record(Sensor.GROUP_HIGH, pair.highGroup, at)
            }
            cells?.widest?.let { record(Sensor.SPREAD, it.value.spreadMv, it.at) }
            Batch(samples, pairedWh, pairedKm,
                partial || errors > 0 || rejected > 0 || (energy?.gaps ?: 0) > 0 ||
                    Sensor.ENERGY !in samples || Sensor.DISTANCE !in samples)
        }
    }
}

internal fun Map<Sensor, Reading>.json() = JSONObject().also { obj ->
    forEach { (key, value) -> obj.put(key.name, value.json()) }
}

internal fun JSONObject.readings(): Map<Sensor, Reading> = buildMap {
    for (sensor in Sensor.entries) optJSONObject(sensor.name)?.let { put(sensor, Reading.read(it)) }
}
