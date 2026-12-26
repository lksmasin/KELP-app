package page.kelp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import page.kelp.core.player.SubtitleCharsetDecoder

class SubtitleCharsetDecoderTest {

    @Test
    fun `decodes valid UTF-8 Czech and Slovak text losslessly`() {
        val sample = "Příliš žluťoučký kůň úpěl ďábelské ódy! Ľuboš a Štefan sa tešia na ďalší diel."
        val bytes = sample.encodeToByteArray()

        assertTrue(SubtitleCharsetDecoder.isValidUtf8(bytes))
        assertEquals(sample, SubtitleCharsetDecoder.decodeToString(bytes, mode = SubtitleCharsetDecoder.MODE_AUTO))
        assertEquals(
            sample,
            SubtitleCharsetDecoder.transcodeToUtf8Bytes(bytes, mode = SubtitleCharsetDecoder.MODE_AUTO).decodeToString()
        )
    }

    @Test
    fun `strips UTF-8 BOM and decodes UTF-16LE BOM subtitles`() {
        val sample = "Český titulek s diakritikou: řšžčěů"
        val utf8WithBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.encodeToByteArray()
        assertEquals(sample, SubtitleCharsetDecoder.decodeToString(utf8WithBom))
        val transcoded = SubtitleCharsetDecoder.transcodeToUtf8Bytes(utf8WithBom)
        assertFalse(transcoded.size >= 3 && transcoded[0] == 0xEF.toByte() && transcoded[1] == 0xBB.toByte())
        assertEquals(sample, transcoded.decodeToString())

        val utf16Le = ByteArray(2 + sample.length * 2)
        utf16Le[0] = 0xFF.toByte()
        utf16Le[1] = 0xFE.toByte()
        for (i in sample.indices) {
            val code = sample[i].code
            utf16Le[2 + i * 2] = (code and 0xFF).toByte()
            utf16Le[3 + i * 2] = ((code ushr 8) and 0xFF).toByte()
        }
        assertEquals(sample, SubtitleCharsetDecoder.decodeToString(utf16Le))
    }

    @Test
    fun `auto-detects Windows-1250 Czech and Slovak subtitles accurately`() {
        // "Příliš žluťoučký kůň úpěl ďábelské ódy, „Štěpán“" in Windows-1250
        val cp1250Bytes = byteArrayOf(
            0x50, 0xF8.toByte(), 0xED.toByte(), 0x6C, 0x69, 0x9A.toByte(), 0x20, // Příliš 
            0x9E.toByte(), 0x6C, 0x75, 0x9D.toByte(), 0x6F, 0x75, 0xE8.toByte(), 0x6B, 0xFD.toByte(), 0x20, // žluťoučký 
            0x6B, 0xF9.toByte(), 0xF2.toByte(), 0x20, // kůň 
            0xFA.toByte(), 0x70, 0xEC.toByte(), 0x6C, 0x20, // úpěl 
            0xEF.toByte(), 0xE1.toByte(), 0x62, 0x65, 0x6C, 0x73, 0x6B, 0xE9.toByte(), 0x20, // ďábelské 
            0xF3.toByte(), 0x64, 0x79, 0x2C, 0x20, // ódy, 
            0x84.toByte(), 0x8A.toByte(), 0x74, 0xEC.toByte(), 0x70, 0xE1.toByte(), 0x6E, 0x93.toByte() // „Štěpán“
        )
        assertFalse(SubtitleCharsetDecoder.isValidUtf8(cp1250Bytes))
        val decoded = SubtitleCharsetDecoder.decodeToString(cp1250Bytes, mode = SubtitleCharsetDecoder.MODE_AUTO)
        assertEquals("Příliš žluťoučký kůň úpěl ďábelské ódy, „Štěpán“", decoded)

        val transcoded = SubtitleCharsetDecoder.transcodeToUtf8Bytes(cp1250Bytes, mode = SubtitleCharsetDecoder.MODE_AUTO)
        assertTrue(SubtitleCharsetDecoder.isValidUtf8(transcoded))
        assertEquals("Příliš žluťoučký kůň úpěl ďábelské ódy, „Štěpán“", transcoded.decodeToString())
    }

    @Test
    fun `auto-detects ISO-8859-2 Czech and Slovak subtitles accurately`() {
        // "Štěpán a Ľuboš žijú v Košiciach" in ISO-8859-2:
        // Š=A9, ě=EC, á=E1, Ľ=A5, š=B9, ž=BE, ú=FA
        val iso2Bytes = byteArrayOf(
            0xA9.toByte(), 0x74, 0xEC.toByte(), 0x70, 0xE1.toByte(), 0x6E, 0x20, // Štěpán 
            0x61, 0x20, // a 
            0xA5.toByte(), 0x75, 0x62, 0x6F, 0xB9.toByte(), 0x20, // Ľuboš 
            0xBE.toByte(), 0x69, 0x6A, 0xFA.toByte(), 0x20, // žijú 
            0x76, 0x20, // v 
            0x4B, 0x6F, 0xB9.toByte(), 0x69, 0x63, 0x69, 0x61, 0x63, 0x68 // Košiciach
        )
        assertFalse(SubtitleCharsetDecoder.isValidUtf8(iso2Bytes))
        val decoded = SubtitleCharsetDecoder.decodeToString(iso2Bytes, mode = SubtitleCharsetDecoder.MODE_AUTO)
        assertEquals("Štěpán a Ľuboš žijú v Košiciach", decoded)
    }

    @Test
    fun `maps encoding mode to mpv sub-codepage correctly`() {
        assertEquals("+cp1250", SubtitleCharsetDecoder.mpvSubCodepageOption("auto"))
        assertEquals("utf-8", SubtitleCharsetDecoder.mpvSubCodepageOption("utf-8"))
        assertEquals("cp1250", SubtitleCharsetDecoder.mpvSubCodepageOption("windows-1250"))
        assertEquals("iso-8859-2", SubtitleCharsetDecoder.mpvSubCodepageOption("iso-8859-2"))
    }
}
