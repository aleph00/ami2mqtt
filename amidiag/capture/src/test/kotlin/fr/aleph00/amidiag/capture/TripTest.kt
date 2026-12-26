package fr.aleph00.amidiag.capture

import java.nio.file.Files
import kotlin.test.*

class TripTest {
    private val dir = Files.createTempDirectory("ami-report").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test fun checkpointOnlyIncludesClosedSegments() {
        val snapshots = mutableListOf<Trip>()
        SessionJournal(dir) { 0L }.use { journal ->
            journal.afterRotation = {
                assertTrue(dir.walk().any { it.name == "000000.log.gz" })
                assertTrue(dir.walk().any { it.name == "000000.csv.gz" })
                snapshots.add(journal.summary(0, 0)!!)
            }
            journal.receive("580 EC FF 88 13 00 32 00 00", 0)
            assertTrue(snapshots.isEmpty())
            journal.receive("580 EC FF 88 13 00 31 00 00", 60_000_000_000)
            assertEquals(50, snapshots.single().traction!!.value.socPct)
            assertEquals(49, journal.summary(0, 0)!!.traction!!.value.socPct)
        }
    }

    @Test fun sessionIncludesStopsGapsAndReconnects() {
        SessionJournal(dir) { 0L }.use {
            it.receive("581 00 00 00 00 00 00 00 00", 0)
            it.receive("580 EC FF 88 13 00 32 00 00", 0)
            it.receive("580 EC FF 88 13 00 32 00 00", 500_000_000)
            it.disconnect()
            it.receive("581 00 00 00 00 51 00 00 2F", 61_000_000_000)
            it.receive("580 00 00 68 10 00 31 00 00", 62_000_000_000)
            val t = it.summary(1, 0)!!
            assertEquals(62L, t.seconds)
            assertEquals(8.1, t.distanceKm)
            assertEquals(47, t.maxSpeed)
            assertEquals(50, t.startSoc)
            assertEquals(49, t.traction!!.value.socPct)
            assertEquals(42.0, t.minPack)
            assertEquals(50.0 / 3600, t.energy!!.netWh, 1e-10)
            assertEquals(50.0 / 3600 / 81, t.consumption!!, 1e-10)
        }
    }

    @Test fun missingDataAndZeroDistance() {
        SessionJournal(dir) { 0L }.use {
            it.receive("bad", 0)
            assertNull(it.summary(0, 1))
            it.receive("580 EC FF 88 13 00 00 00 00", 0)
            assertNull(it.summary(0, 1)!!.distanceKm)
            assertNull(it.summary(0, 1)!!.energy)
            it.receive("581 00 00 00 00 01 00 00 00", 1)
            it.receive("581 00 00 00 00 01 00 00 00", 2)
            it.receive("580 EC FF 88 13 00 00 00 00", 100_000_000)
            assertEquals(0.0, it.summary(0, 1)!!.distanceKm)
            assertNull(it.summary(0, 1)!!.consumption)
            it.receive("581 00 00 00 00 00 00 00 00", 100_000_001)
            assertNull(it.summary(0, 1)!!.distanceKm)
        }
    }

    @Test fun cellExtremaKeepGroupsAndSpreadFromIndividualFrames() {
        SessionJournal(dir) { 0L }.use {
            it.receive("593 5E 01 1C 90 05 50 20 00", 0) // 350–356
            it.receive("593 60 01 08 B0 05 60 20 00", 1) // 352–364
            it.disconnect()
            it.receive("593 6D 01 10 C0 05 80 20 00", 2) // 365–368
            it.receive("593 5E 01 00 90 05 50 20 00", 3) // invalid group
            val stats = it.summary(0, 0)!!.cells!!
            assertEquals(CellPair(350, 356, 7, 5), stats.lowest.value)
            assertEquals(CellPair(365, 368, 4, 8), stats.highest.value)
            assertEquals(CellPair(352, 364, 2, 6), stats.widest.value)
        }
    }

    @Test fun experimentalFieldsRequireConsistentEncoding() {
        assertEquals(CellPair(350, 356, 7, 5), CellPair.from593("593 5E 01 1C 90 05 50 20 00"))
        assertNull(CellPair.from593("593 5E 01 00 90 05 50 20 00"))
        assertNull(CellPair.from593("593 5E 01 1C 90 05 70 20 00"))
        assertNull(CellPair.from593("593 5E 01 1C 90 04 50 20 00"))
    }
}
