package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.*
import java.io.Writer
import java.time.Instant
import java.util.Locale

internal const val CSV_HEADER =
    "timestamp,elapsed_s,voltage_V,discharge_current_A,discharge_power_W,soc_pct," +
    "discharged_Wh,recovered_Wh,net_Wh,gap,odometer_km,speed_kmh,distance_km,odo_age_s," +
    "discharged_Ah,recovered_Ah,net_Ah,cell_mean_V,cell_mean_minus_candidate_mV," +
    "cell_candidate_V,cell_593_raw,cell_593_hex,age_593_s," +
    "battery_temp1_raw,battery_temp2_raw,temp_594_hex,age_594_s," +
    "charge_remaining_s_candidate,charge_582_hex,age_582_s," +
    "charger_pct_candidate,charger_591_hex,age_591_s"

/** Session-wide state, independent of file rotation. Only numbers, ISO UTC and verified hex enter CSV. */
internal class TelemetryCsv {
    private var initialKm: Double? = null
    private var previousGaps = 0L
    private var hasSample = false
    private var interrupted = false
    private val hex = mutableMapOf<String, String>()
    private val whitespace = Regex("[ \\t]+")

    fun disconnect() {
        interrupted = hasSample
        hex.clear()
    }

    fun record(out: Writer, t: Telemetry, result: ElmLine, line: String, utc: Instant, ns: Long, elapsed: Long) {
        when (result) {
            is Motion -> if (initialKm == null) initialKm = result.odometerKm
            is Candidate -> {
                val fields = line.trim().split(whitespace)
                hex[fields.first()] = fields.drop(1).joinToString(" ").lowercase()
            }
            is Traction -> {
                val e = t.energy
                val motion = t.motion?.freshAt(ns)
                val cell = t.cell?.freshAt(ns)
                val temps = t.temperatures?.freshAt(ns)
                val remaining = t.remaining?.freshAt(ns)
                val charger = t.charger?.freshAt(ns)
                val mean = result.voltageV / 12
                fun age(value: Observation<*>?) = value?.ageNs(ns)?.let { seconds(it, 3) }
                val fields = listOf(
                    utc, seconds(elapsed, 6), result.voltageV.fixed(2), result.dischargeCurrentA.fixed(1),
                    result.dischargePowerW.fixed(2), result.socPct, e.dischargedWh.fixed(6), e.recoveredWh.fixed(6),
                    e.netWh.fixed(6), if (interrupted || e.gaps > previousGaps) 1 else 0,
                    motion?.odometerKm?.fixed(1), motion?.speedKmh,
                    motion?.let { (it.odometerKm - checkNotNull(initialKm)).fixed(1) }, age(t.motion),
                    e.dischargedAh.fixed(6), e.recoveredAh.fixed(6), e.netAh.fixed(6),
                    mean.fixed(4), cell?.let { ((mean - it.volts) * 1000).fixed(1) },
                    cell?.volts?.fixed(2), cell?.raw, cell?.let { hex["593"] }, age(t.cell),
                    temps?.firstRaw, temps?.secondRaw, temps?.let { hex["594"] }, age(t.temperatures),
                    remaining?.secondsCandidate, remaining?.let { hex["582"] }, age(t.remaining),
                    charger?.percentCandidate, charger?.let { hex["591"] }, age(t.charger),
                )
                out.write(fields.joinToString(",", postfix = "\n") { it?.toString().orEmpty() })
                previousGaps = e.gaps
                hasSample = true
                interrupted = false
            }
            else -> Unit
        }
    }

    private fun seconds(ns: Long, digits: Int) = (ns / 1e9).fixed(digits)
    private fun Double.fixed(digits: Int) = "%.${digits}f".format(Locale.ROOT, this)
}
