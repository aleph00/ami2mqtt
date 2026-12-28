package fr.aleph00.amidiag.can

import java.time.LocalDate

/** Experimental fields from the December recordings, separately aged per channel. */
data class Channel(val raw: Int, val atNs: Long) {
    fun fresh(now: Long, ttl: Long = 2_500_000_000L) = (now - atNs) in 0..ttl
    val volts get() = raw * 5.0 / 16384
    val celsius: Double? get() {
        val i = (1..thresholds.lastIndex).firstOrNull { raw.toDouble() in thresholds[it]..thresholds[it - 1] }
            ?: return null
        return 3 + i + (thresholds[i - 1] - raw) / (thresholds[i - 1] - thresholds[i])
    }
}

// docs/ami-5c0-temperature.csv, 4..28 °C. Do not extrapolate.
private val thresholds = doubleArrayOf(
    5997.5, 5907.5, 5821.5, 5733.5, 5643.5, 5555.5, 5466.5, 5377.5, 5284.5,
    5199.5, 5102.5, 5008.5, 4915.5, 4820.5, 4724.5, 4637.5, 4543.5, 4453.5,
    4352.5, 4264.5, 4175.5, 4075.5, 3976.5, 3900.5, 3794.0
)

data class Multiplex(val bank: Int, val mux: Int, val x: Int, val y: Int) : Measurement
data class Page(val code: Int, val word: Int, val date: LocalDate?) : Measurement
data class Battery(
    val cells: List<Channel?> = List(12) { null },
    val probes: List<Channel?> = List(8) { null },
    val pages: Map<Int, Observation<Page>> = emptyMap()
) {
    internal fun update(sample: Multiplex, ns: Long): Battery {
        val bank = sample.bank - 1
        if (bank !in 0..1) return this
        val x = Channel(sample.x, ns)
        val y = Channel(sample.y, ns)
        return when (sample.mux) {
            0, 2, 3 -> {
                val index = 6 * bank + when (sample.mux) { 0 -> 0; 2 -> 2; else -> 4 }
                copy(cells = cells.toMutableList().apply {
                    this[index] = y.copy(raw = 8192 + y.raw)
                    this[index + 1] = x
                })
            }
            9, 10, 11 -> copy(probes = probes.toMutableList().apply {
                val offset = 4 * bank
                when (sample.mux) {
                    9 -> this[offset] = x
                    10 -> { this[offset + 1] = y; this[offset + 2] = x }
                    11 -> this[offset + 3] = y
                }
            })
            else -> this
        }
    }
}

internal fun chargeDate(b: IntArray): LocalDate? {
    fun bcd(i: Int): Int {
        require(b[i] shr 4 <= 9 && b[i] and 15 <= 9)
        return 10 * (b[i] shr 4) + (b[i] and 15)
    }
    return runCatching { LocalDate.of(2000 + bcd(5), bcd(4), bcd(3)) }.getOrNull()
}
