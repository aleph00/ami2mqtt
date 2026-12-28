package fr.aleph00.amidiag

import fr.aleph00.amidiag.capture.Trip
import org.json.JSONObject
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset

internal val sessionName = Regex("ami-([0-9]{13})-[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
internal val segmentName = Regex("[0-9]{6,}\\.(log|csv)\\.gz(\\.part)?")
internal const val SUMMARY = "bilan.json"

internal fun File.atomicText(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    tmp.outputStream().use { it.write(text.toByteArray()); it.fd.sync() }
    Files.move(tmp.toPath(), toPath(), ATOMIC_MOVE)
}

internal fun Trip.saveSummary(root: File, filter: String) {
    val data = JSONObject().put("schema", 1).put("session", id).put("filter", filter)
        .put("closed_at", Instant.now().toString()).put("status", "closed").put("seconds", seconds).put("distance_km", distanceKm)
        .put("net_Wh", energy?.netWh).put("recovered_Wh", energy?.recoveredWh)
        .put("consumption_kWh_100km", consumption).put("start_soc_pct", startSoc)
        .put("errors", errors).put("rejected", rejected).put("gaps", energy?.gaps)
        .put("readings", Batch.from(this)?.readings()?.json())
    File(File(root, id), SUMMARY).atomicText(data.toString())
}

internal fun sha256() = MessageDigest.getInstance("SHA-256")
internal fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal class TripArchive(val folder: File) {
    private val id = folder.name
    private val start = Instant.ofEpochMilli(requireNotNull(sessionName.matchEntire(id)).groupValues[1].toLong())
    val name = "${start.atOffset(ZoneOffset.UTC).toLocalDate()}-$id.tar"
    val files = checkNotNull(folder.listFiles()).filter {
        segmentName.matches(it.name) && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS)
    }.sortedBy { it.name }
    val empty get() = files.isEmpty()
    private val summary = File(folder, SUMMARY)
    val interrupted = files.any { it.name.endsWith(".part") } ||
        files.groupBy { it.name.substringBefore('.') }.any { it.value.size != 2 }
    private val metadata = if (summary.isFile && !interrupted) summary.readBytes() else
        JSONObject().put("schema", 1).put("session", id)
            .put("status", if (interrupted) "interrupted" else "unconfirmed").toString().toByteArray()

    // Receipts are scoped to one destination and one local snapshot. Never include them in the tar.
    private val snapshot = sha256().apply {
        update(metadata)
        files.forEach { update("${it.name}:${it.length()}:${it.lastModified()}\n".toByteArray()) }
    }.digest().hex()
    val receipt = File(folder, "sftp.json")

    fun verified(destination: String): Boolean {
        if (!receipt.isFile) return false
        val data = runCatching { JSONObject(receipt.readText()) }.getOrNull() ?: return false
        return data.optString("destination") == destination && data.optString("snapshot") == snapshot
    }

    fun confirm(destination: String, digest: String) {
        receipt.atomicText(JSONObject().put("destination", destination).put("snapshot", snapshot)
            .put("name", name).put("sha256", digest).put("verified_at", Instant.now().toString()).toString())
    }

    /** Fixed order, modes and timestamps make retries byte-identical across process restarts. */
    fun build(target: File, allowed: () -> Boolean, available: Long = target.absoluteFile.parentFile!!.usableSpace): String {
        check(!empty)
        val needed = files.sumOf { it.length() + 1200 } + metadata.size + 4096
        if (available < needed + 1024 * 1024) throw ArchiveSpace()
        return writeTar(target.outputStream().buffered(), allowed).first
    }

    /** Reproduce the exact TAR hash and manifest without allocating a second archive on disk. */
    fun proof(allowed: () -> Boolean) = writeTar(object : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }, allowed)

    private fun writeTar(output: OutputStream, allowed: () -> Boolean): Pair<String, String> {
        val digest = sha256()
        val manifest = StringBuilder()
        DigestOutputStream(output, digest).use { out ->
            val buffer = ByteArray(65536)
            fun entry(name: String, size: Long, input: InputStream) {
                out.write(tarHeader(name, size, start.epochSecond))
                val hash = sha256()
                var count = 0L
                while (true) {
                    check(allowed())
                    val n = input.read(buffer)
                    if (n < 0) break
                    count += n
                    hash.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
                check(count == size)
                out.write(ByteArray(((512 - size % 512) % 512).toInt()))
                if (name != MANIFEST) manifest.append(hash.digest().hex()).append("  ").append(name).append('\n')
            }
            files.forEach { file -> file.inputStream().use { entry(file.name, file.length(), it) } }
            entry(SUMMARY, metadata.size.toLong(), metadata.inputStream())
            val sums = manifest.toString().toByteArray()
            entry("SHA256SUMS", sums.size.toLong(), sums.inputStream())
            out.write(ByteArray(1024))
        }
        check(TripArchive(folder).snapshot == snapshot)
        return digest.digest().hex() to manifest.toString()
    }
}

internal class ArchiveSpace : IOException()

// Minimal POSIX ustar subset for short ASCII filenames and regular files only.
private fun tarHeader(name: String, size: Long, seconds: Long): ByteArray {
    val block = ByteArray(512)
    fun field(offset: Int, text: String) { text.toByteArray(Charsets.US_ASCII).copyInto(block, offset) }
    fun octal(offset: Int, digits: Int, value: Long) {
        val text = value.toString(8)
        require(value >= 0 && text.length <= digits)
        field(offset, text.padStart(digits, '0'))
    }
    require(name.length < 100 && '/' !in name)
    field(0, name)
    field(100, "0000600")
    octal(108, 7, 0)
    octal(116, 7, 0)
    octal(124, 11, size)
    octal(136, 11, seconds)
    field(148, "        0")
    field(257, "ustar")
    field(263, "00")
    octal(148, 6, block.sumOf { it.toInt() and 255 }.toLong())
    block[154] = 0
    return block
}
