package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.*
import java.time.Instant
import kotlin.math.roundToInt

/** Hypothesis from the December recordings, not an identified BMS minimum/maximum. */
data class CellPair(val low: Int, val high: Int, val lowGroup: Int, val highGroup: Int) {
    val spreadMv get() = (high - low) * 10

    companion object {
        internal fun from593(line: String): CellPair? {
            val b = line.trim().split(Regex("[ \\t]+")).drop(1).map { it.toInt(16) }
            val low = b[0] + 256 * b[1]
            val high = (b[3] + 256 * b[4]) shr 2
            val i = b[2] shr 2
            val j = b[5] shr 4
            if (i !in 1..12 || j !in 1..12 || i == j || high < low ||
                b[2] % 4 != 0 || b[3] % 4 != 0 || b[5] % 16 != 0) return null
            return CellPair(low, high, i, j)
        }
    }
}

data class Observed<T>(val value: T, val at: Instant)

data class CellStats(
    val latest: Observed<CellPair>,
    val lowest: Observed<CellPair> = latest,
    val highest: Observed<CellPair> = latest,
    val widest: Observed<CellPair> = latest
) {
    internal fun add(sample: Observed<CellPair>) = CellStats(
        sample,
        if (sample.value.low < lowest.value.low) sample else lowest,
        if (sample.value.high > highest.value.high) sample else highest,
        if (sample.value.spreadMv > widest.value.spreadMv) sample else widest
    )
}

data class Trip(
    val id: String,
    val seconds: Long,
    val distanceKm: Double?,
    val energy: Energy?,
    val startSoc: Int?,
    val traction: Observed<Traction>?,
    val motion: Observed<Motion>?,
    val cells: CellStats?,
    val maxSpeed: Int?,
    val minPack: Double?,
    val maxCurrent: Double?,
    val errors: Int,
    val rejected: Int,
) {
    val consumption: Double? get() =
        if (energy != null && distanceKm != null && distanceKm > 0) energy.netWh / (10 * distanceKm) else null
}

/** Survives reconnects and segment rotation. Only accepted measurements contribute. */
internal class TripAccumulator {
    private var firstNs: Long? = null
    private var lastNs = 0L
    private var initialKm: Double? = null
    private var invalidOdo = false
    private var startSoc: Int? = null
    private var traction: Observed<Traction>? = null
    private var motion: Observed<Motion>? = null
    private var cells: CellStats? = null
    private var maxSpeed: Int? = null
    private var minPack: Double? = null
    private var maxCurrent: Double? = null
    private var intervals = 0

    fun accept(result: ElmLine, line: String, ns: Long, utc: Instant, integrated: Boolean) {
        when (result) {
            is Traction -> {
                if (startSoc == null) startSoc = result.socPct
                if (integrated) intervals++
                traction = Observed(result, utc)
                minPack = minOf(minPack ?: result.voltageV, result.voltageV)
                maxCurrent = maxOf(maxCurrent ?: result.dischargeCurrentA, result.dischargeCurrentA)
            }
            is Motion -> {
                if (initialKm == null) initialKm = result.odometerKm
                if (result.odometerKm < (motion?.value?.odometerKm ?: 0.0)) invalidOdo = true
                motion = Observed(result, utc)
                maxSpeed = maxOf(maxSpeed ?: 0, result.speedKmh)
            }
            is CellVoltageCandidate -> {
                val pair = CellPair.from593(line) ?: return
                val sample = Observed(pair, utc)
                cells = cells?.add(sample) ?: CellStats(sample)
            }
            else -> return
        }
        if (firstNs == null) firstNs = ns
        lastNs = ns
    }

    fun snapshot(id: String, energy: Energy, errors: Int, rejected: Int): Trip? {
        val first = firstNs ?: return null
        val distance = motion?.let {
            if (invalidOdo) null else ((it.value.odometerKm - checkNotNull(initialKm)) * 10).roundToInt() / 10.0
        }
        return Trip(id, (lastNs - first + 500_000_000L) / 1_000_000_000L, distance, energy.takeIf { intervals > 0 },
            startSoc, traction, motion, cells, maxSpeed, minPack, maxCurrent, errors, rejected)
    }
}
