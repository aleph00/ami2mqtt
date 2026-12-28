package fr.aleph00.amidiag

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.time.Instant
import java.time.temporal.ChronoUnit

internal val delays = listOf(7, 15, 30, 60, 90)
internal fun retention(value: Any?) = (value as? Int)?.takeIf { it in delays } ?: 0
internal fun expired(end: Instant, days: Int, now: Instant) =
    days in delays && end.isBefore(now.minus(days.toLong(), ChronoUnit.DAYS))

internal const val CLEANUP = "cleanup.json"
internal const val MANIFEST = "SHA256SUMS"
internal val transferLock = Any()
internal val cleanupGate = Any()

internal data class Policy(
    val destination: String?, val days: Int, val pinned: Set<String> = emptySet(),
    val blocked: String? = null, val now: Instant = Instant.now()
)

internal data class LocalTrip(
    val folder: File, val bytes: Long, val reason: String?, val end: Instant? = null,
    val digest: String? = null
) {
    val eligible get() = reason == null
}

internal fun File.sessionFolders() = checkNotNull(listFiles()).filter {
    sessionName.matches(it.name) && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS)
}.sortedByDescending { it.name }

internal fun File.regular() = Files.isRegularFile(toPath(), NOFOLLOW_LINKS)
internal fun File.marker() = resolve(CLEANUP)

/** Metadata-only estimate. A receipt never grants permission to delete. */
internal fun inspect(folder: File, policy: Policy): LocalTrip {
    var bytes = 0L
    var end: Instant? = null
    fun protected(reason: String) = LocalTrip(folder, bytes, reason, end)
    try {
        check(Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS))
        val start = Instant.ofEpochMilli(sessionName.matchEntire(folder.name)!!.groupValues[1].toLong())
        val entries = checkNotNull(folder.listFiles())
        val segments = entries.filter { segmentName.matches(it.name) }
        bytes = segments.filter { it.regular() }.sumOf { it.length() }
        val marker = folder.marker()
        val resuming = marker.exists()
        if (segments.isEmpty()) return protected(if (resuming) "Journaux déjà retirés" else "Aucun journal")
        if (entries.any { !it.regular() || it.name.endsWith(".part") }) return protected("Session interrompue ou fichier partiel")
        val summary = folder.resolve(SUMMARY)
        if (!summary.regular()) return protected("Clôture inconnue")
        val data = JSONObject(summary.readText())
        if (data.getString("session") != folder.name || data.getString("status") != "closed")
            return protected("Session non clôturée")
        if (data.getInt("errors") != 0 || data.getInt("rejected") != 0 || data.optLong("gaps", 0) != 0L)
            return protected("Erreurs ou lacunes de capture")
        // v0.3 writes the summary atomically only at close. Never age from the start timestamp.
        end = if (data.has("closed_at")) Instant.parse(data.getString("closed_at"))
              else Instant.ofEpochMilli(summary.lastModified())
        if (end < start || end > policy.now || data.getLong("seconds") !in 0..(end.epochSecond - start.epochSecond + 2) ||
            segments.any { it.lastModified() > end.toEpochMilli() + 2000L })
            return protected("Date de fin douteuse")
        if (folder.name in policy.pinned) return protected("Trajet épinglé")
        policy.blocked?.let { return protected(it) }
        if (policy.destination == null) return protected("SFTP indisponible")
        val archive = TripArchive(folder)
        if (!archive.receipt.regular()) return protected("Transfert non confirmé")
        val receipt = JSONObject(archive.receipt.readText())
        val hash = receipt.getString("sha256")
        if (receipt.getString("destination") != policy.destination || receipt.getString("name") != archive.name ||
            !hash.matches(Regex("[0-9a-f]{64}"))) return protected("Destination ou reçu différent")
        if (resuming) {
            val state = JSONObject(marker.readText())
            if (state.getString("sha256") != hash || state.getString("state") != "pending" ||
                state.getString("destination") != policy.destination || !folder.resolve(MANIFEST).regular())
                return protected("Nettoyage à contrôler")
        } else {
            if (archive.interrupted) return protected("Paire de segments incomplète")
            if (!archive.verified(policy.destination)) return protected("Fichiers modifiés depuis le transfert")
        }
        if (!expired(end, policy.days, policy.now)) return protected("Délai non dépassé")
        return LocalTrip(folder, bytes, null, end, hash)
    } catch (_: Exception) {
        return protected("Métadonnées illisibles")
    }
}
