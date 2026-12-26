package fr.aleph00.amidiag

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import fr.aleph00.amidiag.dashboard.CellScale
import fr.aleph00.amidiag.dashboard.Zone

internal fun CellScale.fields() = listOf(min, red, orange, max).map(::volts)

internal fun Activity.showScaleDialog(initial: CellScale, save: (CellScale) -> Unit) {
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(12), dp(24), dp(8))
    }
    val preview = VoltageBar(this)
    val caption = TextView(this)
    form.addView(caption)
    form.addView(preview, MATCH_PARENT, dp(56))
    val thresholds = TextView(this).apply { setTextColor(muted) }
    form.addView(thresholds)
    val slider = SeekBar(this).apply { contentDescription = "Tension d’essai en centivolts" }
    form.addView(slider)
    val labels = listOf("Minimum de l’échelle", "Seuil rouge", "Seuil orange", "Maximum de l’échelle")
    val inputs = labels.map { title ->
        val field = EditText(this).apply {
            id = View.generateViewId()
            keyListener = DigitsKeyListener.getInstance("0123456789,.")
            setSingleLine()
            setSelectAllOnFocus(true)
        }
        form.addView(TextView(this).apply {
            text = title
            labelFor = field.id
        })
        form.addView(field)
        field
    }
    val error = TextView(this).apply {
        text = "Deux décimales maximum. Respecter l’ordre minimum < rouge < orange < maximum."
        setTextColor(Zone.RED.color)
    }
    form.addView(error)
    fun fill(scale: CellScale) {
        inputs.zip(scale.fields()).forEach { (field, text) -> field.setText(text) }
    }
    fun read() = CellScale.parse(inputs.map { it.text.toString() })

    fill(initial)
    val dialog = AlertDialog.Builder(this)
        .setTitle("Jauge de tension (V)")
        .setView(ScrollView(this).apply { addView(form) })
        .setNeutralButton("Par défaut", null)
        .setNegativeButton("Annuler", null)
        .setPositiveButton("Enregistrer") { _, _ -> read()?.let(save) }
        .show()
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { fill(CellScale()) }
    fun showPreview(scale: CellScale, value: Int) {
        caption.text = "Aperçu fictif · ${volts(value)} V"
        caption.setTextColor(scale.zone(value).color)
        preview.update(scale, value)
    }
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
            if (fromUser) read()?.let { showPreview(it, value) }
        }
        override fun onStartTrackingTouch(bar: SeekBar) = Unit
        override fun onStopTrackingTouch(bar: SeekBar) = Unit
    })
    fun refresh() {
        val scale = read()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = scale != null
        error.visibility = if (scale == null) View.VISIBLE else View.GONE
        slider.isEnabled = scale != null
        thresholds.text = scale?.let { "Rouge < ${volts(it.red)} V   ·   Orange < ${volts(it.orange)} V" }.orEmpty()
        if (scale == null) {
            caption.text = "Aperçu indisponible"
            caption.setTextColor(muted)
            preview.update(initial, null)
        } else {
            slider.min = 0
            slider.max = scale.max
            slider.min = scale.min
            slider.progress = scale.red
            showPreview(scale, slider.progress)
        }
    }
    val watcher = object : TextWatcher {
        override fun afterTextChanged(s: Editable?) = refresh()
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
    }
    inputs.forEach { it.addTextChangedListener(watcher) }
    refresh()
}
