package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.*
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface SerialLink : Closeable {
    fun connect()
    val input: InputStream
    val output: OutputStream
}

data class LiveData(
    val traction: Observation<Traction>?,
    val motion: Observation<Motion>?,
    val cell: Observation<CellVoltageCandidate>?,
    val lastFrameNs: Long?,
    val battery: Battery = Battery(),
    val limits: Observation<ChargerCandidate>? = null,
    val temperatures: Observation<TemperatureCandidates>? = null,
    val remaining: Observation<ChargeRemainingCandidate>? = null,
    val pair: CellPair? = null,
    val whPerKm: Double? = null,
    val trip: Trip? = null,
)

data class CaptureState(
    val message: String,
    val errors: Int = 0,
    val invalidLines: Int = 0,
    val data: LiveData? = null,
    val finished: Boolean = false,
)

/** One manual session, including its reconnects. Call run() once on a worker thread. */
class Capture(
    private val directory: File,
    val filter: CanFilter,
    private val clock: () -> Long,
    private val open: () -> SerialLink,
    private val retryMs: Long = 3000,
    private val checkpoint: (Trip) -> Unit = {},
) {
    @Volatile var state = CaptureState("Ouverture du journal")
        private set
    private val stopped = CountDownLatch(1)
    @Volatile private var active: SerialLink? = null
    private var errors = 0
    private var invalid = 0
    private var pair: CellPair? = null
    private var lastFrame: Long? = null

    fun stop() {
        stopped.countDown()
        active?.let { runCatching { it.close() } }
    }

    private fun publish(message: String, data: LiveData? = null, finished: Boolean = false) {
        state = CaptureState(message, errors, invalid, data, finished)
    }

    private fun receive(log: SessionJournal, line: String): ElmLine {
        val ns = clock()
        val result = log.receive(line, ns)
        val telemetry = log.telemetry
        when (result) {
            is ElmLine.Invalid -> invalid++
            is ElmLine.MonitorEvent -> return result
            else -> lastFrame = ns
        }
        if (result is CellVoltageCandidate) pair = CellPair.from593(line)
        with(telemetry) {
            publish("Capture · ${filter.mask}", LiveData(traction, motion, cell, lastFrame,
                battery, charger, temperatures, remaining, pair, consumption.whPerKm, log.summary(errors, invalid)))
        }
        return result
    }

    private fun attempt(log: SessionJournal) {
        publish("Connexion SPP")
        log.event("Connexion SPP")
        open().use { link ->
            active = link
            val watchdog = Executors.newSingleThreadScheduledExecutor()
            val timeout = Deadline("connexion SPP", clock() + 15_000_000_000L)
            try {
                if (stopped.count == 0L) return
                watchdog.scheduleAtFixedRate({
                    if (timeout.expired(clock())) runCatching { link.close() }
                }, 250, 250, TimeUnit.MILLISECONDS)
                link.connect()
                publish("Configuration ELM")
                val monitor = ElmMonitor(link.input, link.output, log::event) { phase ->
                    if (stopped.count == 0L) throw IOException("Arrêt demandé")
                    timeout.renew(phase, clock())
                    if (phase == "ATMA" && state.data == null) {
                        publish("Attente CAN · ${filter.mask}", LiveData(null, null, null, null))
                    }
                }
                monitor.run(filter) { receive(log, it) }
            } catch (e: IOException) {
                if (e !is Refused && timeout.expired(clock())) {
                    throw IOException("Délai dépassé : ${timeout.phase}", e)
                }
                throw e
            } finally {
                watchdog.shutdownNow()
                active = null
            }
        }
    }

    private fun record(log: SessionJournal): String {
        log.event("Début v0.4.0 filtre=${filter.mask} temps=UTC delta_ns session=${log.id}")
        var end = "Capture arrêtée"
        while (stopped.count > 0) {
            try {
                attempt(log)
            } catch (e: Exception) {
                if (e is JournalFailure) throw e
                if (stopped.count == 0L) break
                errors++
                val cause = e.message ?: e.javaClass.simpleName
                val retry = e is IOException && e !is Refused
                val message = if (retry) "$cause · Reconnexion" else "Arrêt · $cause"
                publish(message)
                log.event(message)
                if (!retry) {
                    end = message
                    break
                }
                stopped.await(retryMs, TimeUnit.MILLISECONDS)
            } finally {
                log.disconnect()
                pair = null
                lastFrame = null
            }
        }
        log.event("$end erreurs=$errors invalides=$invalid lacunes=${log.telemetry.energy.gaps}")
        return end
    }

    fun run(): Trip? {
        var trip: Trip? = null
        val end = try {
            val journal = SessionJournal(directory, clock)
            journal.afterRotation = { journal.summary(errors, invalid)?.let(checkpoint) }
            val message = journal.use { record(it) }
            trip = journal.summary(errors, invalid)
            message
        } catch (e: Exception) {
            errors++
            "Arrêt · Journal inaccessible ou incomplet : ${e.cause?.message ?: e.message}"
        }
        publish(end, finished = true)
        return trip
    }
}

private class Deadline(var phase: String, private var limit: Long) {
    @Synchronized fun expired(now: Long) = now >= limit

    @Synchronized fun renew(command: String, now: Long) {
        if (expired(now)) throw IOException("Délai dépassé : $phase")
        phase = command
        limit = now + 5_000_000_000L
    }
}
