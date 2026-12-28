package fr.aleph00.amidiag

import android.app.AlertDialog
import android.os.Bundle
import android.widget.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

class StorageSettings : WifiSettings() {
    private val storage by lazy { Storage(applicationContext) }
    private var days = 30
    private var sequence = 0
    private var busy = false
    @Volatile private var open = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refresh()
    }

    override fun onDestroy() {
        open = false
        super.onDestroy()
    }

    private fun refresh() {
        val token = ++sequence
        form.removeAllViews()
        label("Stockage du téléphone", 22)
        val info = label("Inventaire des journaux…")
        thread {
            val result = runCatching {
                val rules = storage.policy(days)
                val rows = storage.inventory(rules)
                val auto = storage.autoDays
                val next = if (auto == 0) emptyList() else storage.inventory(rules.copy(days = auto)).filter { it.eligible }
                Triple(rows, rules, next)
            }
            runOnUiThread {
                if (!open || token != sequence) return@runOnUiThread
                result.onFailure { info.setText(R.string.inventory_error) }
                    .onSuccess { (rows, rules, next) ->
                        info.text = getString(R.string.local_volume, rows.sumOf { it.bytes }.volume())
                        controls(rows, rules, next)
                    }
            }
        }
    }

    private fun controls(rows: List<LocalTrip>, rules: Policy, next: List<LocalTrip>) {
        val auto = storage.autoDays
        val options = listOf(0) + delays
        fun delay(value: Int) = if (value == 0) "Jamais" else "Après $value jours"
        label("Nettoyage automatique", 19)
        button(delay(auto)) {
            AlertDialog.Builder(this).setTitle("Après archivage SFTP")
                .setSingleChoiceItems(options.map(::delay).toTypedArray(), options.indexOf(auto)) { dialog, i ->
                    dialog.dismiss()
                    val chosen = options[i]
                    if (chosen == 0) {
                        storage.automatic(0)
                        refresh()
                    } else AlertDialog.Builder(this).setTitle("Activer le nettoyage automatique ?")
                        .setMessage("Retirer les journaux locaux de plus de $chosen jours après vérification de leur archive sur le Wi-Fi autorisé. Les bilans et les archives distantes restent disponibles.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Activer") { _, _ -> storage.automatic(chosen); refresh() }.show()
                }.setNegativeButton("Annuler", null).show()
        }
        label(when {
            auto == 0 -> "Aucune suppression automatique."
            rules.destination == null -> "Suspendu · SFTP indisponible."
            rules.blocked != null -> "Suspendu · ${rules.blocked}."
            else -> "Prochaine synchronisation SFTP · estimation ${next.size} trajet(s) · ${next.sumOf { it.bytes }.volume()}"
        })
        label("Nettoyage manuel", 19)
        label("Seuls les journaux locaux seront retirés. Vérification du manifeste et relecture de chaque TAR sur le Wi-Fi autorisé avant suppression.")
        storage.prefs.getString("report", null)?.let { label(it) }
        button("Trajets de plus de $days jours") {
            AlertDialog.Builder(this).setTitle("Filtre manuel")
                .setSingleChoiceItems(delays.map { "Plus de $it jours" }.toTypedArray(), delays.indexOf(days)) { dialog, i ->
                    days = delays[i]
                    dialog.dismiss()
                    refresh()
                }.show()
        }
        button("Actualiser") { refresh() }
        val choices = mutableMapOf<LocalTrip, CheckBox>()
        val all = button("Tout sélectionner") {
            val selected = choices.values.any { !it.isChecked }
            choices.values.forEach { it.isChecked = selected }
        }
        fun selected() = choices.filterValues { it.isChecked }.keys.toList()
        val confirm = button("Examiner") {
            val targets = selected()
            val destination = rules.destination ?: return@button
            AlertDialog.Builder(this).setTitle("Retirer les journaux locaux ?")
                .setMessage("${targets.size} trajet(s) · ${targets.sumOf { it.bytes }.volume()} maximum.\nLes bilans, reçus, manifestes et archives distantes sont conservés.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Vérifier et retirer") { _, _ ->
                    if (!busy) clean(targets, destination)
                }.show()
        }
        fun update() {
            val targets = selected()
            all.isEnabled = choices.isNotEmpty()
            all.text = if (targets.isNotEmpty() && targets.size == choices.size) "Tout désélectionner" else "Tout sélectionner"
            confirm.isEnabled = targets.isNotEmpty()
            confirm.text = resources.getQuantityString(R.plurals.selected_volume, targets.size,
                targets.size, targets.sumOf { it.bytes }.volume())
        }
        val format = DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm:ss").withZone(ZoneId.systemDefault())
        label("${rows.count { it.eligible }} sélectionnable(s) sur ${rows.size} · ${rows.filter { it.eligible }.sumOf { it.bytes }.volume()}")
        for (row in rows) {
            val id = row.folder.name
            val start = Instant.ofEpochMilli(id.split('-')[1].toLong())
            val box = CheckBox(this).apply {
                text = getString(R.string.trip_volume, format.format(start), row.bytes.volume())
                isEnabled = row.eligible
                setOnCheckedChangeListener { _, _ -> update() }
                form.addView(this)
            }
            if (row.eligible) choices[row] = box
            label(row.reason ?: storage.prefs.getString(id, null) ?: "Archive à revérifier")
            if (row.bytes > 0) {
                val pinned = id in rules.pinned
                button(if (pinned) "Désépingler" else "Épingler") {
                    storage.pin(id, !pinned)
                    refresh()
                }
            }
        }
        update()
    }

    private fun clean(rows: List<LocalTrip>, destination: String) {
        busy = true
        form.removeAllViews()
        label("Vérification des archives…", 20)
        label("Fermer cet écran interrompt les retraits restants.")
        thread {
            try {
                storage.manual(rows, days, destination) { open }
            } catch (_: Exception) {
                storage.report("Vérification interrompue · vérifier le réseau, le serveur et les réglages SFTP")
            }
            runOnUiThread {
                busy = false
                if (open) refresh()
            }
        }
    }
}
