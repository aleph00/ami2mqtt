package fr.aleph00.amidiag.can

data class Observation<T : Measurement>(val value: T, val observedNs: Long) {
    fun ageNs(nowNs: Long): Long? = (nowNs - observedNs).takeIf { it >= 0 }

    fun freshAt(nowNs: Long, maxAgeNs: Long = 2_500_000_000L): T? =
        ageNs(nowNs)?.takeIf { it <= maxAgeNs }?.let { value }
}

/** One instance per session. Feed complete lines in reception order on a single thread. */
class Telemetry {
    var traction: Observation<Traction>? = null
        private set
    var motion: Observation<Motion>? = null
        private set
    var cell: Observation<CellVoltageCandidate>? = null
        private set
    var temperatures: Observation<TemperatureCandidates>? = null
        private set
    var remaining: Observation<ChargeRemainingCandidate>? = null
        private set
    var charger: Observation<ChargerCandidate>? = null
        private set
    var battery = Battery()
        private set
    val consumption = fr.aleph00.amidiag.dashboard.ConsumptionWindow()
    var energy = Energy()
        private set

    fun accept(line: String, monotonicNs: Long): ElmLine {
        val result = decodeElmLine(line)
        when (result) {
            is Traction -> {
                traction?.let { previous ->
                    if (monotonicNs - previous.observedNs !in 1..500_000_000L) consumption.reset()
                    energy = energy.add(previous.value, result, monotonicNs - previous.observedNs)
                }
                traction = Observation(result, monotonicNs)
            }
            is Motion -> {
                motion = Observation(result, monotonicNs)
                if (traction?.freshAt(monotonicNs, 500_000_000L) != null)
                    consumption.add(monotonicNs, result.odometerKm, energy.netWh)
                else consumption.reset()
            }
            is Multiplex -> battery = battery.update(result, monotonicNs)
            is Page -> battery = battery.copy(pages = battery.pages + (result.code to Observation(result, monotonicNs)))
            is CellVoltageCandidate -> cell = Observation(result, monotonicNs)
            is TemperatureCandidates -> temperatures = Observation(result, monotonicNs)
            is ChargeRemainingCandidate -> remaining = Observation(result, monotonicNs)
            is ChargerCandidate -> charger = Observation(result, monotonicNs)
            is ElmLine.MonitorEvent -> disconnect()
            is ElmLine.Invalid, is ElmLine.Unsupported -> Unit
        }
        return result
    }

    /** Also call on transport loss. Keep totals but never interpolate across a reconnect. */
    fun disconnect() {
        battery = Battery()
        consumption.reset()
        traction = null
        motion = null
        cell = null
        temperatures = null
        remaining = null
        charger = null
    }
}
