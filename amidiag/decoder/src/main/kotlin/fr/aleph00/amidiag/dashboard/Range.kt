package fr.aleph00.amidiag.dashboard

import kotlin.math.floor
import kotlin.math.roundToInt

data class RangeSettings(val capacityAh: Double = 88.8, val reserve: Int = 10) {
    init { require(capacityAh in 1.0..200.0 && reserve in 0..50) }

    fun km(soc: Int?, whPerKm: Double?): Int? {
        if (soc == null || soc !in 0..100) return null
        if (soc <= reserve) return 0
        if (whPerKm == null || !whPerKm.isFinite() || whPerKm <= 0) return null
        val result = floor(capacityAh * 44 * (soc - reserve) / 100 / whPerKm)
        return if (result <= Int.MAX_VALUE) result.toInt() else null
    }
}

/** Pair cumulative net energy with each odometer sample, within one continuous acquisition. */
class ConsumptionWindow {
    private data class Point(val ns: Long, val deciKm: Int, val wh: Double)
    private val points = ArrayDeque<Point>()
    var whPerKm: Double? = null
        private set

    fun reset() {
        points.clear()
        whPerKm = null
    }

    fun add(ns: Long, km: Double, netWh: Double) {
        val current = Point(ns, (km * 10).roundToInt(), netWh)
        points.lastOrNull()?.let {
            if (ns - it.ns !in 1..2_500_000_000L || current.deciKm < it.deciKm) reset()
        }
        points.addLast(current)
        while (ns - points.first().ns > 900_000_000_000L) points.removeFirst()
        val first = points.first()
        val distance = (current.deciKm - first.deciKm) / 10.0
        whPerKm = if (distance > 0) (netWh - first.wh) / distance else null
    }
}
