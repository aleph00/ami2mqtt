package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.ElmLine
import fr.aleph00.amidiag.can.Telemetry
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.time.Instant
import java.util.UUID
import java.util.zip.GZIPOutputStream

/** A write failure must terminate capture, never trigger a Bluetooth retry. */
internal class JournalFailure(cause: IOException) : Exception(cause)

internal class SessionJournal(directory: File, private val clock: () -> Long) : Closeable {
    private val start = clock()
    private var lastFlush = start
    val id = "ami-${Instant.now().toEpochMilli()}-${UUID.randomUUID()}"
    private val folder = Files.createDirectory(directory.toPath().resolve(id))
    private var segment: Segment? = null
    private val csv = TelemetryCsv()
    val telemetry = Telemetry()
    private val trip = TripAccumulator()
    var afterRotation: (() -> Unit)? = null

    fun summary(errors: Int, rejected: Int) = trip.snapshot(id, telemetry.energy, errors, rejected)

    fun disconnect() {
        telemetry.disconnect()
        csv.disconnect()
    }

    fun event(message: String) {
        append("# $message", clock(), event = true)
    }

    fun receive(line: String, ns: Long): ElmLine = checkNotNull(append(line, ns, event = false))

    private fun append(line: String, ns: Long, event: Boolean): ElmLine? {
        val utc = Instant.now()
        val elapsed = ns - start
        val index = elapsed / 60_000_000_000L
        try {
            if (segment?.index != index) {
                if (segment != null) {
                    close()
                    afterRotation?.invoke()
                }
                segment = Segment(folder, index)
            }
            val current = checkNotNull(segment)
            current.raw.write("$utc $elapsed $line\n")
            val previousNs = telemetry.traction?.observedNs
            val result = if (event) null else telemetry.accept(line, ns)
            if (result != null) {
                trip.accept(result, line, ns, utc, previousNs != null && ns - previousNs in 1..500_000_000L)
                csv.record(current.decoded, telemetry, result, line, utc, ns, elapsed)
            }
            if (event || ns - lastFlush >= 1_000_000_000L) {
                current.raw.flush()
                current.decoded.flush()
                lastFlush = ns
            }
            return result
        } catch (e: IOException) {
            segment?.failed = true
            throw JournalFailure(e)
        }
    }

    override fun close() {
        val current = segment
        segment = null
        current?.close()
    }
}

private class Segment(folder: Path, val index: Long) : Closeable {
    private val prefix = index.toString().padStart(6, '0')
    private val rawPath = folder.resolve("$prefix.log.gz.part")
    private val csvPath = folder.resolve("$prefix.csv.gz.part")
    val raw = gzipWriter(rawPath)
    val decoded: BufferedWriter
    var failed = false

    init {
        try {
            decoded = gzipWriter(csvPath)
        } catch (e: IOException) {
            raw.close()
            throw e
        }
        try {
            decoded.write(CSV_HEADER + "\n")
        } catch (e: IOException) {
            failed = true
            close()
            throw e
        }
    }

    override fun close() {
        // Both streams must finish (including CRC trailers) before publishing either file.
        raw.use { decoded.close() }
        if (!failed) {
            Files.move(rawPath, rawPath.resolveSibling("$prefix.log.gz"), ATOMIC_MOVE)
            Files.move(csvPath, csvPath.resolveSibling("$prefix.csv.gz"), ATOMIC_MOVE)
        }
    }
}

private class JournalGzip(output: OutputStream) : GZIPOutputStream(output, 8192, true) {
    init { def.setLevel(3) }
}

private fun gzipWriter(path: Path): BufferedWriter {
    val stream = Files.newOutputStream(path, CREATE_NEW).buffered()
    return try {
        JournalGzip(stream).bufferedWriter(Charsets.UTF_8)
    } catch (e: IOException) {
        stream.close()
        throw e
    }
}
