package fr.aleph00.amidiag.can

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ElmDecoderTest {
    // Three examples from ami-retro-ingenierie-2026-11-29.md, section 4.
    @Test fun recordedTraction() {
        val sample = assertIs<Traction>(decodeElmLine("580 F3 FF 51 13 0A 63 13 00"))
        assertEquals(Traction(1.3, 49.45, 99), sample)
        assertEquals(64.285, sample.dischargePowerW, 1e-10)
    }

    @Test fun recordedCandidates() {
        val cell = assertIs<CellVoltageCandidate>(decodeElmLine("593 9A 01 10 68 06 A0 20 00"))
        assertEquals(410, cell.raw)
        assertEquals(4.10, cell.volts)
        assertEquals(TemperatureCandidates(11, 12), decodeElmLine("594 0B 00 05 0C 00 08 02 00"))
    }

    @Test fun signedCurrentUnsignedVoltageAndWhitespace() {
        assertEquals(Traction(3276.8, 655.35, 100), decodeElmLine(" 580\t00 80 ff  ff 00 64 00 00\r\n"))
        assertEquals(Traction(-3276.7, 0.0, 0), decodeElmLine("580 ff 7f 00 00 00 00 00 00"))
    }

    @Test fun odometerUsesThreeUnsignedBytes() {
        assertEquals(Motion(12345.6, 42), decodeElmLine("581 FF FF FF FF 40 E2 01 2A"))
        assertEquals(Motion(1677721.5, 0), decodeElmLine("581 00 00 00 00 FF FF FF 00"))
    }

    @Test fun temperatureWordsAreUnsigned() {
        assertEquals(TemperatureCandidates(256, 65534), decodeElmLine("594 00 01 00 FE FF 00 00 00"))
    }

    @Test fun experimentalValuesAndSentinels() {
        fun seconds(word: String) =
            assertIs<ChargeRemainingCandidate>(decodeElmLine("582 $word 00 00 00 00 00 00")).secondsCandidate
        fun percent(word: String) =
            assertIs<ChargerCandidate>(decodeElmLine("591 $word 00 00 00 00 00 00")).percentCandidate
        assertEquals(513, seconds("01 02"))
        assertNull(seconds("FF FF"))
        assertEquals(0, percent("00 00"))
        assertEquals(100, percent("64 00"))
        assertNull(percent("65 00"))
        assertNull(percent("00 01"))
    }

    @Test fun malformedLinesCannotBecomeData() {
        for (line in listOf("", "ATMA", "580 RTR", "00000580 00 00 00 00 00 00 00 00",
            "580 00 00 00 00 00 00 00 GG", "580 0 00 00 00 00 00 00 00",
            "580 00 00 00 00\r00 00 00 00", "580 00 00 00 00 00 00 00 00 00",
            "581 00 00 00 00 00 00 00", "593 9A 01", "580 8 00 00 00 00 00 00 00 00")) {
            assertIs<ElmLine.Invalid>(decodeElmLine(line), line)
        }
    }

    @Test fun distinguishesInvalidAndUnknown() {
        assertEquals(ElmLine.Invalid.ID, decodeElmLine("800 00 00 00 00 00 00 00 00"))
        assertEquals(ElmLine.Unsupported(0x7ff), decodeElmLine("7ff 00 00 00 00 00 00 00 00"))
        assertEquals(ElmLine.Invalid.SOC, decodeElmLine("580 00 00 00 00 00 65 00 00"))
    }
}
