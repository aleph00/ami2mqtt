package fr.aleph00.amidiag.dashboard

import fr.aleph00.amidiag.can.CellVoltageCandidate
import fr.aleph00.amidiag.can.Observation

enum class Zone { RED, ORANGE, NEUTRAL }
enum class CellStatus { DISCONNECTED, EXCLUDED_58X, WAITING, STALE, CURRENT }

data class CellReading(val status: CellStatus, val raw: Int? = null)

fun cellReading(
    observation: Observation<CellVoltageCandidate>?,
    nowNs: Long,
    connected: Boolean,
    filter58X: Boolean,
): CellReading = when {
    !connected -> CellReading(CellStatus.DISCONNECTED)
    filter58X -> CellReading(CellStatus.EXCLUDED_58X)
    observation == null -> CellReading(CellStatus.WAITING)
    else -> observation.freshAt(nowNs)?.let { CellReading(CellStatus.CURRENT, it.raw) }
        ?: CellReading(CellStatus.STALE)
}

// All settings use the same integer centivolts as 0x593.
data class CellScale(val min: Int = 250, val red: Int = 280, val orange: Int = 300, val max: Int = 420) {
    init {
        require(valid(min, red, orange, max))
    }

    fun zone(raw: Int): Zone = when {
        raw < red -> Zone.RED
        raw < orange -> Zone.ORANGE
        else -> Zone.NEUTRAL
    }

    fun position(raw: Int): Float = (raw.coerceIn(min, max) - min).toFloat() / (max - min)

    companion object {
        private fun valid(min: Int, red: Int, orange: Int, max: Int) =
            min >= 0 && min < red && red < orange && orange < max && max <= 65535

        private val volts = Regex("[0-9]{1,3}([.,][0-9]{1,2})?")

        fun parse(fields: List<String>): CellScale? {
            if (fields.size != 4) return null
            val (min, red, orange, max) = fields.map {
                val text = it.trim().replace(',', '.')
                if (!volts.matches(text)) return null
                text.substringBefore('.').toInt() * 100 +
                    text.substringAfter('.', "").padEnd(2, '0').toInt()
            }
            return if (valid(min, red, orange, max)) CellScale(min, red, orange, max) else null
        }
    }
}
