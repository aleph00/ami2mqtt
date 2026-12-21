package fr.aleph00.amidiag.can

data class Energy(
    val dischargedWh: Double = 0.0,
    val recoveredWh: Double = 0.0,
    val dischargedAh: Double = 0.0,
    val recoveredAh: Double = 0.0,
    val gaps: Long = 0,
) {
    val netWh get() = dischargedWh - recoveredWh
    val netAh get() = dischargedAh - recoveredAh

    internal fun add(before: Traction, after: Traction, deltaNs: Long): Energy {
        if (deltaNs !in 1L..500_000_000L) return copy(gaps = gaps + 1)
        val hours = deltaNs / 3_600_000_000_000.0
        val p0 = before.dischargePowerW
        val p1 = after.dischargePowerW
        val i0 = before.dischargeCurrentA
        val i1 = after.dischargeCurrentA
        return copy(
            dischargedWh = dischargedWh + positiveArea(p0, p1, hours),
            recoveredWh = recoveredWh + positiveArea(-p0, -p1, hours),
            dischargedAh = dischargedAh + positiveArea(i0, i1, hours),
            recoveredAh = recoveredAh + positiveArea(-i0, -i1, hours),
        )
    }
}

// Integral above zero of a linear segment. Power and current can cross at different times.
private fun positiveArea(start: Double, end: Double, hours: Double): Double {
    val high = maxOf(start, end)
    val low = minOf(start, end)
    return when {
        high <= 0 -> 0.0
        low >= 0 -> (high + low) * hours / 2
        else -> high * hours / 2 * (high / (high - low))
    }
}
