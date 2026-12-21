package fr.aleph00.amidiag.capture

import fr.aleph00.amidiag.can.ElmLine
import fr.aleph00.amidiag.can.Measurement
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class CanFilter(val mask: String) { STANDARD("58X"), EXPERIMENTAL("5XX") }

internal class Refused(command: String) : IOException("Configuration refusée ou ambiguë : $command")

/** One socket, one configuration. Only these fixed adapter commands can be written. */
internal class ElmMonitor(
    input: InputStream,
    private val output: OutputStream,
    private val event: (String) -> Unit,
    private val deadline: (String) -> Unit,
) {
    private val stream = input.buffered()

    private fun send(command: String) {
        deadline(command)
        event("TX $command")
        output.write((command + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun read(): Char {
        val byte = stream.read()
        if (byte < 0) throw EOFException("Liaison série interrompue")
        return byte.toChar()
    }

    private fun configure(command: String) {
        send(command)
        val reply = StringBuilder()
        while (true) {
            val c = read()
            if (c == '>') break
            if (reply.length >= 4096) throw Refused(command)
            reply.append(c)
        }
        event("RX " + reply.toString().replace("\r", "\\r").replace("\n", "\\n") + ">")
        val lines = reply.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val payload = if (lines.firstOrNull() == command) lines.drop(1) else lines
        if (command == "ATZ") {
            if (payload.isEmpty() || payload.any { '?' in it || it.contains("ERROR", true) }) throw Refused(command)
        } else if (payload != listOf("OK")) {
            throw Refused(command)
        }
    }

    fun run(filter: CanFilter, receive: (String) -> ElmLine) {
        listOf("ATZ", "ATE0", "ATL0", "ATS1", "ATH1", "ATSP6", "ATCAF0", "ATCFC0",
            "ATCSM1", "ATCRA${filter.mask}").forEach(::configure)
        send("ATMA")
        val line = StringBuilder()
        try {
            while (true) {
                val c = read()
                if (c != '\r' && c != '\n' && c != '>') {
                    if (line.length >= 4096) throw IOException("Ligne ELM trop longue")
                    line.append(c)
                    continue
                }
                if (line.isNotEmpty()) {
                    val text = line.toString()
                    line.clear()
                    when (val result = receive(text)) {
                        is ElmLine.MonitorEvent -> throw IOException("ELM : $result")
                        is Measurement, is ElmLine.Unsupported -> deadline("ATMA")
                        is ElmLine.Invalid -> if (text.trim() == "?") throw Refused("ATMA")
                    }
                }
                if (c == '>') {
                    receive(">")
                    throw IOException("Arrêt ATMA (invite ELM)")
                }
            }
        } finally {
            if (line.isNotEmpty()) event("Ligne interrompue : $line")
        }
    }
}
