package fr.aleph00.amidiag

import java.time.Instant
import java.time.temporal.ChronoUnit.DAYS
import kotlin.test.*

class RetentionTest {
    private val now = Instant.parse("2026-12-28T12:00:00Z")

    @Test fun strictlyOlderAndFailClosed() {
        for (d in delays) {
            val end = now.minus(d.toLong(), DAYS)
            assertFalse(expired(end, d, now))
            assertTrue(expired(end.minusMillis(1), d, now))
            assertFalse(expired(end.plusMillis(1), d, now))
        }
        for (v in listOf(null, "7", 0, 6, 8, 100, -1)) assertEquals(0, retention(v))
    }

    @Test fun mockupVolumes() {
        val safe = mapOf(7 to 6.1, 33 to 4.6, 42 to 9.3, 62 to 8.1, 94 to 7.8)
        fun selected(days: Int) = safe.filterKeys { expired(now.minus(it.toLong(), DAYS), days, now) }
        assertEquals(listOf(0,4,4,4,2,1), (listOf(0) + delays).map { selected(it).size })
        assertEquals(29.8, selected(30).values.sum(), 0.0001)
    }
}
