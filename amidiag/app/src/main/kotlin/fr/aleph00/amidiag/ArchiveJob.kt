package fr.aleph00.amidiag

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jcraft.jsch.SftpException
import android.os.PersistableBundle
import kotlin.concurrent.thread

private const val ARCHIVE_JOB = 303

internal fun Context.scheduleArchive() {
    val store = ArchiveStore(this)
    val jobs = getSystemService(JobScheduler::class.java)
    if (!store.enabled) {
        jobs.cancel(ARCHIVE_JOB)
        return
    }
    val job = JobInfo.Builder(ARCHIVE_JOB, ComponentName(this, ArchiveJob::class.java))
        .setExtras(PersistableBundle().apply { putString("cleanup", Storage(this@scheduleArchive).generation) })
        .setRequiredNetwork(wifi()).setPersisted(true)
        .setBackoffCriteria(60000, JobInfo.BACKOFF_POLICY_LINEAR).build()
    if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS) store.message("Planification refusée")
}

class ArchiveJob : JobService() {
    @Volatile private var active: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        active = params
        thread(name = "ami-sftp") {
            val store = ArchiveStore(this)
            val revision = store.version
            fun current() = active === params && store.enabled && store.version == revision
            val retry = try {
                synchronized(transferLock) {
                    if (!current()) false else deliver(params, store, ::current)
                }
            } catch (e: Exception) {
                if (current()) store.message(when {
                    BluetoothCapture.running -> "En pause pendant la capture"
                    e is HostMismatch -> "Clé d’hôte différente · connexion refusée"
                    e is ArchiveSpace -> "Espace local insuffisant pour le fichier TAR"
                    e is SecurityException -> "Vérifier les autorisations Wi-Fi"
                    e is SftpException -> "Vérifier le dossier, les droits et l’espace du serveur"
                    e is SshFailure -> e.problem.label
                    e is UnsupportedOperationException -> "Extension OpenSSH hardlink requise"
                    else -> "Archivage interrompu · reprise en attente"
                })
                e !is HostMismatch && e !is UnsupportedOperationException && (e !is SshFailure || e.problem.retry)
            }
            Handler(Looper.getMainLooper()).post {
                if (active === params) {
                    active = null
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (active === params) active = null
        return true
    }

    private fun deliver(params: JobParameters, store: ArchiveStore, current: () -> Boolean): Boolean {
        fun ready() = current() && !BluetoothCapture.running
        if (!ready()) return true
        val config = checkNotNull(store.config())
        val storage = Storage(this)
        val days = storage.autoDays
        val generation = params.extras.getString("cleanup")
        fun automatic() = days != 0 && generation != null && generation == storage.generation && days == storage.autoDays
        val pending = filesDir.sessionFolders().asReversed().filterNot { it.marker().exists() }
            .map { TripArchive(it) }.filter { !it.empty && !it.verified(config.destination) }
        if (pending.isEmpty() && !store.prefs.getBoolean("check", false) &&
            (!automatic() || storage.inventory(storage.policy(days)).none { it.eligible })) return false
        return onHomeWifi(params, config.ssid, ::ready, store::message) { network, allowed ->
            var conflict: String? = null
            withSftp(config, phoneKey(), { network.socketFactory.createSocket() }, allowed) { remote ->
                pending.forEachIndexed { index, archive ->
                    check(allowed())
                    store.message("Archivage ${index + 1} / ${pending.size}")
                    try {
                        archive.transfer(remote, config.destination, cacheDir, allowed)
                    } catch (e: ArchiveConflict) {
                        conflict = e.file
                    }
                }
                if (conflict == null && automatic() && allowed()) {
                    val rows = storage.inventory(storage.policy(days)).filter { it.eligible }
                    if (rows.isNotEmpty()) storage.execute(remote, rows, days) { allowed() && automatic() }
                }
            }
            if (!allowed()) return@onHomeWifi true
            store.prefs.edit().putBoolean("check", false).apply()
            store.message(when {
                conflict != null -> "Conflit · fichier conservé sur le serveur · $conflict"
                pending.isEmpty() -> "Dossier accessible · aucun trajet en attente"
                else -> "${pending.size} archive(s) vérifiée(s)"
            })
            false
        }
    }
}
