package fr.aleph00.amidiag.capture

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import kotlin.test.*

internal fun File.unzipLines() = GZIPInputStream(inputStream()).bufferedReader().use { it.readLines() }
internal fun File.rawLines() = walk().single { it.name.endsWith(".log.gz") }.unzipLines()

private const val SAMPLE = "580 F3 FF 51 13 0A 63 13 00"
private const val MINUTE = 60_000_000_000L

class JournalTest {
    private val dir = Files.createTempDirectory("ami-journal").toFile()
    private val folder get() = dir.listFiles()!!.single()
    private fun csv(index: Int = 0) = File(folder, index.toString().padStart(6, '0') + ".csv.gz").unzipLines()
    private fun fields(row: String) = CSV_HEADER.split(',').zip(row.split(',')).toMap()

    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test fun v3ColumnsFreshnessAndGaps() {
        SessionJournal(dir) { 0L }.use {
            it.receive("581 FF FF FF FF 40 E2 01 2A", 0)
            it.receive("593 9A 01 10 68 06 A0 20 00", 0)
            it.receive("594 0B 00 05 0C 00 08 02 00", 0)
            it.receive("582 FF FF 00 00 00 00 00 00", 0)
            it.receive("591 64 00 00 00 00 00 00 00", 0)
            it.receive("bad", 10)
            it.receive(SAMPLE, 2_500_000_000)
            it.receive(SAMPLE, 3_100_000_000)
            it.receive(SAMPLE, 3_200_000_000)
        }
        val rows = csv()
        assertEquals(4, rows.size)
        assertTrue(rows.all { it.split(',').size == 33 })
        val first = fields(rows[1])
        assertEquals(dir.rawLines().first { it.endsWith(SAMPLE) }.substringBefore(' '), first["timestamp"])
        assertEquals("2.500000", first["elapsed_s"])
        assertEquals("49.45", first["voltage_V"])
        assertEquals("1.3", first["discharge_current_A"])
        assertEquals("12345.6", first["odometer_km"])
        assertEquals("0.0", first["distance_km"])
        assertEquals("4.10", first["cell_candidate_V"])
        assertEquals("9a 01 10 68 06 a0 20 00", first["cell_593_hex"])
        assertEquals("12", first["battery_temp2_raw"])
        assertEquals("", first["charge_remaining_s_candidate"])
        assertEquals("100", first["charger_pct_candidate"])
        val stale = fields(rows[2])
        assertEquals("1", stale["gap"])
        assertEquals("3.100", stale["age_593_s"])
        assertEquals("", stale["cell_593_hex"])
        assertEquals("", stale["odometer_km"])
        assertEquals("0", fields(rows[3])["gap"])
        assertEquals("0.001786", fields(rows[3])["net_Wh"])
        assertTrue(dir.rawLines().any { it.endsWith(" bad") })
    }

    @Test fun reconnectMarksOnlyFirstRowAndClearsCandidate() {
        SessionJournal(dir) { 0L }.use {
            it.receive("593 9A 01 10 68 06 A0 20 00", 0)
            it.receive(SAMPLE, 0)
            it.disconnect()
            it.receive(SAMPLE, 100_000_000)
            it.receive(SAMPLE, 200_000_000)
        }
        val rows = csv().drop(1).map(::fields)
        assertEquals(listOf("0", "1", "0"), rows.map { it["gap"] })
        assertEquals("", rows[1]["cell_candidate_V"])
        assertEquals("", rows[1]["age_593_s"])
        assertEquals("0.000000", rows[1]["net_Wh"])
    }

    @Test fun rotationDoesNotRestartClockOrIntegration() {
        SessionJournal(dir) { 0L }.use {
            it.receive("581 00 00 00 00 00 00 00 00", MINUTE - 200_000_000)
            it.receive(SAMPLE, MINUTE - 100_000_000)
            it.receive(SAMPLE, MINUTE)
            assertEquals(2, csv().size)
            assertEquals(2, folder.listFiles()!!.count { f -> f.name.endsWith(".part") })
        }
        assertEquals(4, folder.listFiles()!!.size)
        assertEquals(CSV_HEADER, csv(1).first())
        val row = fields(csv(1).last())
        assertEquals("60.000000", row["elapsed_s"])
        assertEquals("0.001786", row["net_Wh"])
        assertEquals("0.0", row["odometer_km"])
        assertEquals("0", row["gap"])
        assertEquals(1, File(folder, "000001.log.gz").unzipLines().size)
    }

    @Test fun truncatedLastPairLeavesPreviousMinuteReadable() {
        SessionJournal(dir) { 0L }.use {
            it.receive(SAMPLE, 0)
            it.receive(SAMPLE, MINUTE)
        }
        for (extension in listOf("csv", "log")) {
            val file = File(folder, "000001.$extension.gz")
            val partial = File(folder, file.name + ".part")
            Files.move(file.toPath(), partial.toPath())
            java.io.RandomAccessFile(partial, "rw").use { it.setLength(it.length() - 8) }
            assertFailsWith<java.io.IOException> { partial.unzipLines() }
        }
        SessionJournal(dir) { 0L }.use { it.event("reprise") }
        val original = dir.listFiles()!!.single { File(it, "000001.csv.gz.part").exists() }
        assertEquals(2, File(original, "000000.csv.gz").unzipLines().size)
        assertTrue(original.rawLines().single().endsWith(SAMPLE))
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test fun rotationFailureStopsWithoutDamagingPreviousSegment() {
        SessionJournal(dir) { 0L }.use {
            it.receive(SAMPLE, 0)
            File(folder, "000001.csv.gz.part").writeText("existing")
            assertFailsWith<JournalFailure> { it.receive(SAMPLE, MINUTE) }
        }
        assertEquals("existing", File(folder, "000001.csv.gz.part").readText())
        assertEquals(2, csv().size)
        assertTrue(dir.rawLines().single().endsWith(SAMPLE))
    }
}
