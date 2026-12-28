package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.decodeElmLine
import java.io.*
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.*

private const val FRAME = "580 F3 FF 51 13 0A 63 13 00"
private const val INIT = "ATZ\rATE0\rATL0\rATS1\rATH1\rATSP6\rATCAF0\rATCFC0\rATCSM1\r"
private const val COMMANDS = INIT + "ATCRA58X\rATMA\r"
private const val RESET = "ATZ\r\rELM327 v1.5\r>"
private const val OK = "OK\r>"
private val ready = RESET + "ATE0\rOK\r>" + OK.repeat(8)

private class Fixture(override val input: InputStream) : SerialLink {
    constructor(script: String) : this(script.byteInputStream())
    override val output = ByteArrayOutputStream()
    var closed = false
    override fun connect() = Unit
    override fun close() {
        closed = true
        input.close()
    }
    fun sent() = output.toString("US-ASCII")
}

class CaptureTest {
    private val dir = Files.createTempDirectory("ami-capture").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }
    @Test fun liveBatterySnapshotsOnPassiveStream() {
        val frames = listOf(
            FRAME,
            "5C0 B6 C3 59 A3 90 28 11 1C",
            "5C0 38 31 55 57 A0 BA AC 55",
            "591 69 00 08 01 00 00 00 00",
            "593 0D 01 30 B0 04 50 20 00",
            "580 0A 00 A0 0F 00 32 00 00"
        )
        val writer = PipedOutputStream()
        val pipe = PipedInputStream(writer)
        val blocked = CountDownLatch(1)
        val link = Fixture(object : FilterInputStream(pipe) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (available() == 0) blocked.countDown()
                return super.read(b, off, len)
            }
            override fun close() { writer.close(); super.close() }
        })
        writer.write((ready + frames.joinToString("\r", postfix = "\r")).toByteArray())
        val capture = Capture(dir, CanFilter.EXPERIMENTAL, System::nanoTime, { link })
        val worker = thread(isDaemon = true) { capture.run() }
        try {
            assertTrue(blocked.await(4, TimeUnit.SECONDS))
            val data = assertNotNull(capture.state.data)
            assertEquals(269, data.pair?.low)
            assertEquals(12, data.pair?.lowGroup)
            assertEquals(105, data.limits?.value?.raw)
            assertEquals(5972, data.battery.probes[1]?.raw)
            assertEquals(2.7615, data.battery.cells[11]!!.volts, 0.0001)
            assertTrue(data.traction!!.value.dischargePowerW < 0)
            assertNotNull(data.trip)
            assertEquals(INIT + "ATCRA5XX\rATMA\r", link.sent())
        } finally {
            capture.stop()
            worker.join(3000)
        }
        assertNull(capture.state.data)
        val raw = dir.rawLines()
        assertTrue(frames.all { line -> raw.any { it.endsWith(line) } })
    }

    private fun monitor(link: Fixture, filter: CanFilter = CanFilter.STANDARD, receive: (String) -> Unit = {}) {
        ElmMonitor(link.input, link.output, {}, {}).run(filter) {
            receive(it)
            decodeElmLine(it)
        }
    }

    @Test fun fragmentedStreamAndPrompt() {
        val bytes = (ready + "\r\n$FRAME\r\nbad\n$FRAME>").byteInputStream()
        val link = Fixture(object : FilterInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, 1)
        })
        val lines = mutableListOf<String>()
        assertFailsWith<IOException> { monitor(link) { lines.add(it) } }
        assertEquals(COMMANDS, link.sent())
        assertEquals(listOf(FRAME, "bad", FRAME, ">"), lines)
    }

    @Test fun silentModeRefusalIsTerminalEvenWithStrayOk() {
        for (refusal in listOf("?\r>", "NOT OK\r>", "OK\rERROR\r>", ">")) {
            val link = Fixture(RESET + OK.repeat(7) + refusal + OK)
            assertFailsWith<Refused> { monitor(link) }
            assertEquals(INIT, link.sent())
        }
    }

    @Test fun refuseEveryOtherSetupFailure() {
        for (i in 0..8) {
            val link = Fixture(RESET + OK.repeat(i) + "?\r>")
            assertFailsWith<Refused> { monitor(link) }
            assertFalse("ATMA" in link.sent())
        }
    }

    @Test fun missingPromptDoesNotAdvance() {
        val link = Fixture(RESET + OK.repeat(7) + "OK\r")
        assertFailsWith<EOFException> { monitor(link) }
        assertEquals(INIT, link.sent())
    }

    @Test fun interruptionsStopParsingImmediately() {
        for (event in listOf("BUFFER FULL", "CAN ERROR", "STOPPED", "?", ">")) {
            val link = Fixture(ready + event + "\r$FRAME\r")
            val lines = mutableListOf<String>()
            assertFailsWith<IOException> { monitor(link, CanFilter.EXPERIMENTAL) { lines.add(it) } }
            assertEquals(listOf(event), lines)
            assertEquals(INIT + "ATCRA5XX\rATMA\r", link.sent())
        }
    }

    @Test fun boundedLinesAndResponses() {
        val huge = "A".repeat(4097)
        assertFailsWith<Refused> { monitor(Fixture(huge)) }
        assertFailsWith<IOException> { monitor(Fixture(ready + huge)) }
    }

    @Test fun lossReconfiguresAndLogsRawDataBeforeTerminalRefusal() {
        val first = Fixture(ready + "  $FRAME  \rmalformed\rBUFFER FULL\r")
        val second = Fixture(RESET + OK.repeat(7) + "?\r>")
        val links = listOf(first, second).iterator()
        val capture = Capture(dir, CanFilter.STANDARD, System::nanoTime, { links.next() }, 0)
        capture.run()
        assertTrue(capture.state.finished)
        assertNull(capture.state.data)
        assertEquals(2, capture.state.errors)
        assertEquals(1, capture.state.invalidLines)
        assertTrue(first.closed && second.closed)
        assertEquals(COMMANDS, first.sent())
        assertEquals(INIT, second.sent())
        val log = dir.rawLines()
        assertTrue(log.any { it.endsWith("  $FRAME  ") })
        assertTrue(log.any { it.endsWith("malformed") })
        assertTrue(log.any { it.endsWith("BUFFER FULL") })
        assertTrue(log.last().contains("ATCSM1"))
        assertTrue(log.all { it.split(' ')[0].endsWith('Z') && it.split(' ')[1].toLong() >= 0 })
    }

    @Test fun newSessionNeverOverwritesPrevious() {
        repeat(2) {
            Capture(dir, CanFilter.STANDARD, System::nanoTime, { Fixture(RESET + "?\r>") }).run()
        }
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test fun noBluetoothWithoutWritableJournal() {
        var opened = false
        val capture = Capture(File(dir, "absent"), CanFilter.STANDARD, System::nanoTime, {
            opened = true
            Fixture("")
        })
        capture.run()
        assertFalse(opened)
        assertTrue(capture.state.finished)
        assertTrue("Journal" in capture.state.message)
    }

    @Test fun stopInterruptsBlockedReadAndClearsLiveData() {
        val writer = PipedOutputStream()
        val pipe = PipedInputStream(writer)
        val blocked = CountDownLatch(1)
        val link = Fixture(object : FilterInputStream(pipe) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (available() == 0) blocked.countDown()
                return super.read(b, off, len)
            }
            override fun close() { writer.close(); super.close() }
        })
        writer.write((ready + FRAME + "\r").toByteArray())
        val capture = Capture(dir, CanFilter.STANDARD, System::nanoTime, { link })
        val worker = thread(isDaemon = true) { capture.run() }
        try {
            assertTrue(blocked.await(3, TimeUnit.SECONDS))
            assertEquals(99, capture.state.data?.traction?.value?.socPct)
        } finally {
            capture.stop()
            worker.join(3000)
        }
        assertFalse(worker.isAlive)
        assertTrue(capture.state.finished)
        assertEquals(0, capture.state.errors)
        assertNull(capture.state.data)
        assertTrue(dir.rawLines().joinToString().contains("Capture arrêtée"))
    }

    @Test fun stalledStreamTimesOutAndReinitializes() {
        val now = java.util.concurrent.atomic.AtomicLong()
        val released = CountDownLatch(1)
        val stalled = Fixture(object : InputStream() {
            override fun read(): Int {
                now.set(6_000_000_000L)
                if (!released.await(3, TimeUnit.SECONDS)) throw AssertionError("Watchdog failed")
                return -1
            }
            override fun close() { released.countDown() }
        })
        val refused = Fixture(RESET + "?\r>")
        val links = listOf(stalled, refused).iterator()
        val capture = Capture(dir, CanFilter.STANDARD, now::get, { links.next() }, 0)
        capture.run()
        assertTrue(stalled.closed)
        assertEquals("ATZ\r", stalled.sent())
        assertEquals("ATZ\rATE0\r", refused.sent())
        assertTrue(dir.rawLines().joinToString().contains("Délai dépassé : ATZ"))
    }

    @Test fun reconnectDoesNotReuseMeasurementsOrIntegrateAcrossOutage() {
        val first = Fixture(ready + FRAME + "\r")
        val second = Fixture(ready + FRAME + "\rSTOPPED\r")
        val refused = Fixture(RESET + "?\r>")
        val links = listOf(first, second, refused).iterator()
        val capture = Capture(dir, CanFilter.STANDARD, { 0L }, { links.next() }, 0)
        capture.run()
        assertEquals(COMMANDS, first.sent())
        assertEquals(COMMANDS, second.sent())
        val log = dir.rawLines()
        assertEquals(2, log.count { it.endsWith(FRAME) })
        // A shared previous sample at t=0 would produce a zero-duration gap.
        assertTrue(log.last().contains("lacunes=0"))
        assertNull(capture.state.data)
    }
}
