package fr.aleph00.amidiag

import org.json.JSONObject
import java.io.File
import java.time.Instant

private fun File.digest(allowed: () -> Boolean): String {
    check(regular())
    val size = length()
    return inputStream().use { input ->
        input.hash(size, allowed).also { check(input.read() == -1) }
    }
}

/** Called for one selected snapshot. Never use a filename supplied by a server or a manifest for deletion. */
internal fun LocalTrip.clean(
    remote: ArchiveRemote, policy: () -> Policy, removed: (Long) -> Unit = {}, allowed: () -> Boolean
): Long = synchronized(transferLock) {
    check(eligible && allowed())
    val initial = policy()
    val destination = checkNotNull(initial.destination)
    check(inspect(folder, initial) == this)
    val archive = TripArchive(folder)
    val marker = folder.marker()
    val manifest = folder.resolve(MANIFEST)
    val previous = if (marker.exists()) JSONObject(marker.readText()) else null
    val sums = if (previous == null) {
        val (localHash, content) = archive.proof(allowed)
        check(localHash == digest)
        if (manifest.exists()) check(manifest.regular() && manifest.readText() == content)
        content
    } else {
        check(manifest.digest(allowed) == previous.getString("manifest"))
        manifest.readText()
    }
    check(allowed())
    val length = checkNotNull(remote.size(archive.name))
    check(length > 0 && remote.size(archive.name + ".part") == null)
    remote.read(archive.name).use { check(it.hash(length, allowed) == digest && it.read() == -1) }
    // Also cover an in-place change during the download, even with identical size and mtime.
    val expected = sums.lineSequence().filter { it.isNotEmpty() }.associate {
        it.substringAfter("  ") to it.substringBefore("  ")
    }
    for (file in archive.files + folder.resolve(SUMMARY)) {
        check(expected.getValue(file.name) == file.digest(allowed))
    }
    check(remote.size(archive.name) == length)
    val result = previous ?: JSONObject().put("destination", destination).put("sha256", digest)
        .put("manifest", sha256().digest(sums.toByteArray()).hex())
        .put("state", "pending").put("bytes", bytes)
    synchronized(cleanupGate) {
        val latest = policy()
        check(allowed() && latest.destination == destination && latest.days == initial.days)
        check(inspect(folder, latest) == this)
        if (previous == null) {
            if (!manifest.exists()) manifest.atomicText(sums)
            marker.atomicText(result.toString())
        }
        var freed = 0L
        for (file in archive.files) {
            check(allowed() && file.regular() && !file.name.endsWith(".part"))
            val size = file.length()
            check(file.delete())
            freed += size
            removed(size)
        }
        marker.atomicText(result.put("state", "done").put("finished_at", Instant.now().toString()).toString())
        freed
    }
}
