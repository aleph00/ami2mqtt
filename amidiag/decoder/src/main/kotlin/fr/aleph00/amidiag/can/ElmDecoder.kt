package fr.aleph00.amidiag.can

sealed interface ElmLine {
    data class Unsupported(val id: Int) : ElmLine
    enum class Invalid : ElmLine { FORMAT, ID, DLC, SOC }
    enum class MonitorEvent : ElmLine { BUFFER_FULL, CAN_ERROR, STOPPED, PROMPT }
}

sealed interface Measurement : ElmLine

data class Traction(
    val dischargeCurrentA: Double,
    val voltageV: Double,
    val socPct: Int,
) : Measurement {
    val dischargePowerW: Double get() = voltageV * dischargeCurrentA
}

data class Motion(val odometerKm: Double, val speedKmh: Int) : Measurement

sealed interface Candidate : Measurement
data class CellVoltageCandidate(val raw: Int) : Candidate {
    val volts: Double get() = raw / 100.0
}
data class TemperatureCandidates(val firstRaw: Int, val secondRaw: Int) : Candidate
data class ChargeRemainingCandidate(val raw: Int, val health: Int = 0) : Candidate {
    // Unit unconfirmed. The v3 logger assumes seconds.
    val secondsCandidate: Int? get() = raw.takeUnless { it == 0xffff }
}
data class ChargerCandidate(val raw: Int, val dcl: Int = 0) : Candidate {
    val percentCandidate: Int? get() = raw.takeIf { it <= 100 }
}

private val separator = Regex("[ \\t]+")
private val header = Regex("[0-9A-Fa-f]{3}")
private val octet = Regex("[0-9A-Fa-f]{2}")

/** One ELM line (ATS1, ATH1, no explicit DLC). No serial framing or I/O. */
fun decodeElmLine(line: String): ElmLine {
    val text = line.trim(' ', '\t', '\r', '\n')
    when {
        text.contains("BUFFER FULL", ignoreCase = true) -> return ElmLine.MonitorEvent.BUFFER_FULL
        text.contains("CAN ERROR", ignoreCase = true) -> return ElmLine.MonitorEvent.CAN_ERROR
        text.endsWith('>') -> return ElmLine.MonitorEvent.PROMPT
        text.equals("STOPPED", ignoreCase = true) -> return ElmLine.MonitorEvent.STOPPED
    }

    val fields = text.split(separator)
    if (!header.matches(fields[0])) return ElmLine.Invalid.FORMAT
    val id = fields[0].toInt(16)
    if (id > 0x7ff) return ElmLine.Invalid.ID
    if (fields.size != 9) return ElmLine.Invalid.DLC
    if (fields.drop(1).any { !octet.matches(it) }) return ElmLine.Invalid.FORMAT

    val bytes = IntArray(8) { fields[it + 1].toInt(16) }
    fun le16(offset: Int) = bytes[offset] or (bytes[offset + 1] shl 8)

    return when (id) {
        0x580 -> {
            if (bytes[5] > 100) return ElmLine.Invalid.SOC
            Traction(-le16(0).toShort().toInt() / 10.0, le16(2) / 100.0, bytes[5])
        }
        0x581 -> Motion((le16(4) or (bytes[6] shl 16)) / 10.0, bytes[7])
        0x582 -> ChargeRemainingCandidate(le16(0), bytes[6])
        0x590 -> when (val page = bytes[6]) {
            0x41 -> Page(page, bytes[0], null)
            0x43, 0x44 -> Page(page, le16(0), null)
            0x91 -> Page(page, 0, chargeDate(bytes))
            else -> ElmLine.Unsupported(id)
        }
        0x5C0 -> Multiplex(bytes[3] shr 6, bytes[7] shr 3, le16(2) and 16383, le16(4) shr 3)
        0x591 -> ChargerCandidate(le16(0), le16(2))
        0x593 -> CellVoltageCandidate(le16(0))
        0x594 -> TemperatureCandidates(le16(0), le16(3))
        else -> ElmLine.Unsupported(id)
    }
}
