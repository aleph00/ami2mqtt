package fr.aleph00.amidiag

import android.view.Gravity
import android.view.View
import android.widget.*
import fr.aleph00.amidiag.capture.LiveData
import kotlin.math.ceil
import kotlin.math.floor

internal fun LiveData.temperatureText(now: Long) = temperatures?.freshAt(now)?.let {
    val low = it.firstRaw and 255
    val high = it.secondRaw and 255
    if (low <= high && high < 128) "Mini $low °C   ·   Maxi $high °C (candidats)" else null
}

internal class Diagnostic(private val host: android.content.Context) : LinearLayout(host) {
    init { orientation = VERTICAL }

    private fun text(size: Int = 14, color: Int = muted) = TextView(context).also {
        it.textSize = size.toFloat()
        it.setTextColor(color)
        it.setPadding(0, host.dp(5), 0, host.dp(5))
        addView(it)
    }

    private fun fold(name: String): TextView {
        val link = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false
            text = context.getString(R.string.section_toggle, "›", name)
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(accent)
        }
        addView(link)
        val details = text().apply { visibility = GONE }
        link.setOnClickListener {
            val show = details.visibility == GONE
            link.text = context.getString(R.string.section_toggle, if (show) "⌄" else "›", name)
            details.visibility = if (show) VISIBLE else GONE
        }
        return details
    }

    private val pack = text(19, bright)
    private val motion = text()
    private val title = text(16, bright)
    private val histogram = LinearLayout(context).also { addView(it) }
    private var selected = -1
    private val bars = List(12) { index ->
        val item = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(host.dp(2), 0, host.dp(2), 0)
            isFocusable = true
            setOnClickListener { selected = index }
        }
        histogram.addView(item, LayoutParams(0, host.dp(108), 1f))
        val bar = View(context)
        item.addView(bar, LayoutParams.MATCH_PARENT, 1)
        item.addView(TextView(context).apply {
            text = context.getString(R.string.group_number, index + 1)
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(bright)
        }, LayoutParams.MATCH_PARENT, host.dp(24))
        bar
    }
    private val group = text(15, accent)
    private val freshness = text(13)
    private val extremes = text(16, bright)
    private val thermal = text(16, bright)
    private val probes = List(2) {
        val line = LinearLayout(context)
        addView(line)
        List(4) {
            TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 14f
                setPadding(0, host.dp(6), 0, host.dp(6))
                setBackgroundColor(0xFF172932.toInt())
                line.addView(this, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(2, 2, 2, 2)
                })
            }
        }
    }.flatten()
    private val experimental = fold("Limites et capacité · expérimental")
    private val trip = fold("Trajet et énergie")
    private val point = fold("Point observé et défauts")

    fun display(data: LiveData?, now: Long, filtered: Boolean) {
        val power = data?.traction?.freshAt(now)
        val speed = data?.motion?.freshAt(now)
        pack.text = context.getString(R.string.pack_reading, power?.voltageV?.fmt(2) ?: "—", power?.dischargeCurrentA?.fmt() ?: "—")
        motion.text = context.getString(R.string.motion_reading, speed?.speedKmh ?: "—", speed?.odometerKm?.fmt() ?: "—", power?.socPct ?: "—")
        val bms = data?.battery
        val cells = bms?.cells.orEmpty().map { it?.takeIf { c -> c.fresh(now) }?.volts }
        val values = cells.filterNotNull()
        val low = values.minOrNull()
        val high = values.maxOrNull()
        val focused = if (selected >= 0) selected else cells.indexOf(low).coerceAtLeast(0)
        val bottom = floor(((low ?: 0.0) - 0.02) * 20) / 20
        val top = ceil(((high ?: 0.0) + 0.01) * 20) / 20
        title.text = if (low == null) "12 groupes · indisponibles"
            else "12 groupes     ${bottom.fmt(2)} – ${top.fmt(2)} V"
        bars.forEachIndexed { index, bar ->
            val value = cells.getOrNull(index)
            val item = histogram.getChildAt(index)
            item.isSelected = index == focused
            item.setBackgroundColor(if (item.isSelected) 0xFF25424B.toInt() else 0)
            item.contentDescription = "Groupe ${index + 1} · ${value?.fmt(3) ?: "indisponible"} V"
            bar.setBackgroundColor(when (value) {
                null -> track
                low -> 0xFFFFAA45.toInt()
                high -> accent
                else -> 0xFF64AABE.toInt()
            })
            val h = if (value == null) 2 else (80 * (value - bottom) / (top - bottom)).toInt()
            if (bar.layoutParams.height != host.dp(h)) bar.layoutParams = bar.layoutParams.apply { height = host.dp(h) }
        }
        val age = bms?.cells?.get(focused)?.let { ((now - it.atNs) / 1e9).fmt(2) + " s" } ?: "—"
        group.text = context.getString(R.string.selected_group, focused + 1, cells.getOrNull(focused)?.fmt(3) ?: "—", age, values.size)
        freshness.text = when {
            data == null -> "Hors liaison"
            filtered -> "Filtre 58X · groupes et sondes exclus"
            else -> "0x5C0 · six paires successives · — absente ou périmée"
        }
        val pair = data?.pair?.takeIf { data.cell?.freshAt(now) != null }
        extremes.text = pair?.let {
            "0x593 · extrêmes candidats\nG${it.lowGroup}  ${volts(it.low)} V    Δ ${it.spreadMv} mV    G${it.highGroup}  ${volts(it.high)} V"
        } ?: "0x593 · extrêmes indisponibles"
        thermal.text = context.getString(R.string.thermal_reading, data?.temperatureText(now) ?: "0x594 · extrêmes indisponibles")
        val temps = bms?.probes.orEmpty().map { it?.takeIf { c -> c.fresh(now) } }
        val calibrated = temps.mapNotNull { it?.celsius }
        probes.forEachIndexed { i, label ->
            val channel = temps.getOrNull(i)
            val c = channel?.celsius
            label.text = context.getString(R.string.probe_reading, i + 1, when {
                channel == null -> "—"
                c == null -> "Hors plage"
                else -> "${c.fmt()} °C"
            })
            label.setTextColor(when (c) {
                null -> muted
                calibrated.minOrNull() -> accent
                calibrated.maxOrNull() -> 0xFFFFAA45.toInt()
                else -> bright
            })
        }
        val limits = data?.limits?.freshAt(now)
        fun page(id: Int) = bms?.pages?.get(id)?.freshAt(now, 30_000_000_000L)
        experimental.text = listOf(
            "0x591 · DCL ${limits?.dcl ?: "—"} / CCL ${limits?.raw?.and(255) ?: "—"} · valeurs brutes, unités inconnues",
            "SoH candidat · 0x582 ${data?.remaining?.freshAt(now)?.health ?: "—"} / 0x590-41 ${page(0x41)?.word ?: "—"}",
            "Dernière charge complète présumée · ${page(0x91)?.date ?: "—"}",
            "Compteurs bruts 43 / 44 · ${page(0x43)?.word ?: "—"} / ${page(0x44)?.word ?: "—"}"
        ).joinToString("\n")
        val rate = data?.whPerKm?.takeIf { speed != null && power != null }
        trip.text = context.getString(R.string.trip_display, data?.trip?.recap() ?: "Bilan indisponible", rate?.fmt() ?: "—")
        point.text = context.getString(R.string.observed_point,
            pair?.let { "G${it.lowGroup} · ${volts(it.low)} V" } ?: "—",
            power?.dischargeCurrentA?.fmt() ?: "—")
    }
}
