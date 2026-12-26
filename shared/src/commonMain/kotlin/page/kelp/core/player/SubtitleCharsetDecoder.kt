package page.kelp.core.player

/**
 * Subtitle character-encoding detector and UTF-8 transcoder tailored for Central European
 * (Czech, Slovak, Polish, Hungarian, German) and universal UTF-8/UTF-16 subtitle streams.
 *
 * Ensures SRT/VTT/ASS subtitles encoded in legacy Windows-1250 (CP1250) or ISO-8859-2 (Latin-2)
 * display diacritics accurately on both Android (Media3 ExoPlayer) and Desktop (libmpv).
 */
object SubtitleCharsetDecoder {
    const val MODE_AUTO = "auto"
    const val MODE_UTF8 = "utf-8"
    const val MODE_WINDOWS_1250 = "windows-1250"
    const val MODE_ISO_8859_2 = "iso-8859-2"

    private val CP1250_HIGH_TABLE: CharArray = charArrayOf(
        // 0x80..0x8F
        '\u20AC', '\u0081', '\u201A', '\u0083', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u0088', '\u2030', '\u0160', '\u2039', '\u015A', '\u0164', '\u017D', '\u0179',
        // 0x90..0x9F
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u0098', '\u2122', '\u0161', '\u203A', '\u015B', '\u0165', '\u017E', '\u017A',
        // 0xA0..0xAF
        '\u00A0', '\u02C7', '\u02D8', '\u0141', '\u00A4', '\u0104', '\u00A6', '\u00A7',
        '\u00A8', '\u00A9', '\u015E', '\u00AB', '\u00AC', '\u00AD', '\u00AE', '\u017B',
        // 0xB0..0xBF
        '\u00B0', '\u00B1', '\u02DB', '\u0142', '\u00B4', '\u00B5', '\u00B6', '\u00B7',
        '\u00B8', '\u0105', '\u015F', '\u00BB', '\u013D', '\u02DD', '\u013E', '\u017C',
        // 0xC0..0xCF
        '\u0154', '\u00C1', '\u00C2', '\u0102', '\u00C4', '\u0139', '\u0106', '\u00C7',
        '\u010C', '\u00C9', '\u0118', '\u00CB', '\u011A', '\u00CD', '\u00CE', '\u010E',
        // 0xD0..0xDF
        '\u0110', '\u0143', '\u0147', '\u00D3', '\u00D4', '\u0150', '\u00D6', '\u00D7',
        '\u0158', '\u016E', '\u00DA', '\u0170', '\u00DC', '\u00DD', '\u0162', '\u00DF',
        // 0xE0..0xEF
        '\u0155', '\u00E1', '\u00E2', '\u0103', '\u00E4', '\u013A', '\u0107', '\u00E7',
        '\u010D', '\u00E9', '\u0119', '\u00EB', '\u011B', '\u00ED', '\u00EE', '\u010F',
        // 0xF0..0xFF
        '\u0111', '\u0144', '\u0148', '\u00F3', '\u00F4', '\u0151', '\u00F6', '\u00F7',
        '\u0159', '\u016F', '\u00FA', '\u0171', '\u00FC', '\u00FD', '\u0163', '\u02D9'
    )

    private val ISO8859_2_HIGH_TABLE: CharArray = charArrayOf(
        // 0x80..0x8F (C1 controls)
        '\u0080', '\u0081', '\u0082', '\u0083', '\u0084', '\u0085', '\u0086', '\u0087',
        '\u0088', '\u0089', '\u008A', '\u008B', '\u008C', '\u008D', '\u008E', '\u008F',
        // 0x90..0x9F (C1 controls)
        '\u0090', '\u0091', '\u0092', '\u0093', '\u0094', '\u0095', '\u0096', '\u0097',
        '\u0098', '\u0099', '\u009A', '\u009B', '\u009C', '\u009D', '\u009E', '\u009F',
        // 0xA0..0xAF
        '\u00A0', '\u0104', '\u02D8', '\u0141', '\u00A4', '\u013D', '\u015A', '\u00A7',
        '\u00A8', '\u0160', '\u015E', '\u0164', '\u0179', '\u00AD', '\u017D', '\u017B',
        // 0xB0..0xBF
        '\u00B0', '\u0105', '\u02DB', '\u0142', '\u00B4', '\u013E', '\u015B', '\u02C7',
        '\u00B8', '\u0161', '\u015F', '\u0165', '\u017A', '\u02DD', '\u017E', '\u017C',
        // 0xC0..0xCF (identical to CP1250)
        '\u0154', '\u00C1', '\u00C2', '\u0102', '\u00C4', '\u0139', '\u0106', '\u00C7',
        '\u010C', '\u00C9', '\u0118', '\u00CB', '\u011A', '\u00CD', '\u00CE', '\u010E',
        // 0xD0..0xDF
        '\u0110', '\u0143', '\u0147', '\u00D3', '\u00D4', '\u0150', '\u00D6', '\u00D7',
        '\u0158', '\u016E', '\u00DA', '\u0170', '\u00DC', '\u00DD', '\u0162', '\u00DF',
        // 0xE0..0xEF
        '\u0155', '\u00E1', '\u00E2', '\u0103', '\u00E4', '\u013A', '\u0107', '\u00E7',
        '\u010D', '\u00E9', '\u0119', '\u00EB', '\u011B', '\u00ED', '\u00EE', '\u010F',
        // 0xF0..0xFF
        '\u0111', '\u0144', '\u0148', '\u00F3', '\u00F4', '\u0151', '\u00F6', '\u00F7',
        '\u0159', '\u016F', '\u00FA', '\u0171', '\u00FC', '\u00FD', '\u0163', '\u02D9'
    )

    fun normalizeMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        MODE_UTF8, "utf8" -> MODE_UTF8
        MODE_WINDOWS_1250, "cp1250", "win1250" -> MODE_WINDOWS_1250
        MODE_ISO_8859_2, "latin2", "iso8859-2", "iso88592" -> MODE_ISO_8859_2
        else -> MODE_AUTO
    }

    /**
     * Maps KELP subtitle encoding setting to libmpv's `sub-codepage` option.
     * The `+` prefix tells mpv to try strict UTF-8 first and fall back to cp1250 only on invalid UTF-8 bytes.
     */
    fun mpvSubCodepageOption(mode: String?): String = when (normalizeMode(mode)) {
        MODE_UTF8 -> "utf-8"
        MODE_WINDOWS_1250 -> "cp1250"
        MODE_ISO_8859_2 -> "iso-8859-2"
        else -> "+cp1250"
    }

    /**
     * Returns true iff [bytes] in `[offset, offset + length)` is strictly valid UTF-8
     * (no stray continuation bytes, no truncated multibyte sequences, no overlong forms, no UTF-16 surrogates).
     */
    fun isValidUtf8(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Boolean {
        val end = (offset + length).coerceAtMost(bytes.size)
        var i = offset.coerceAtLeast(0)
        while (i < end) {
            val b0 = bytes[i].toInt() and 0xFF
            when {
                b0 < 0x80 -> i += 1
                b0 in 0xC2..0xDF -> {
                    if (i + 1 >= end) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80) return false
                    i += 2
                }
                b0 in 0xE0..0xEF -> {
                    if (i + 2 >= end) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80 || (b2 and 0xC0) != 0x80) return false
                    if (b0 == 0xE0 && b1 < 0xA0) return false // overlong
                    if (b0 == 0xED && b1 >= 0xA0) return false // UTF-16 surrogate
                    i += 3
                }
                b0 in 0xF0..0xF4 -> {
                    if (i + 3 >= end) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val b3 = bytes[i + 3].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80 || (b2 and 0xC0) != 0x80 || (b3 and 0xC0) != 0x80) return false
                    if (b0 == 0xF0 && b1 < 0x90) return false // overlong
                    if (b0 == 0xF4 && b1 > 0x8F) return false // > U+10FFFF
                    i += 4
                }
                else -> return false
            }
        }
        return true
    }

    /**
     * Decodes raw subtitle bytes into a clean Kotlin UTF-16 [String] using the requested [mode].
     */
    fun decodeToString(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
        mode: String = MODE_AUTO
    ): String {
        val safeOffset = offset.coerceIn(0, bytes.size)
        val safeLen = length.coerceIn(0, bytes.size - safeOffset)
        if (safeLen == 0) return ""

        // 1. Detect explicit BOMs first (UTF-8, UTF-16LE, UTF-16BE)
        if (safeLen >= 3 &&
            (bytes[safeOffset].toInt() and 0xFF) == 0xEF &&
            (bytes[safeOffset + 1].toInt() and 0xFF) == 0xBB &&
            (bytes[safeOffset + 2].toInt() and 0xFF) == 0xBF
        ) {
            return bytes.decodeToString(safeOffset + 3, safeOffset + safeLen)
        }
        if (safeLen >= 2) {
            val b0 = bytes[safeOffset].toInt() and 0xFF
            val b1 = bytes[safeOffset + 1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return decodeUtf16(bytes, safeOffset + 2, safeLen - 2, littleEndian = true)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return decodeUtf16(bytes, safeOffset + 2, safeLen - 2, littleEndian = false)
            }
        }

        // Fast path: pure ASCII
        var hasHighByte = false
        val end = safeOffset + safeLen
        for (i in safeOffset until end) {
            if ((bytes[i].toInt() and 0x80) != 0) {
                hasHighByte = true
                break
            }
        }
        if (!hasHighByte) {
            return bytes.decodeToString(safeOffset, end)
        }

        return when (normalizeMode(mode)) {
            MODE_UTF8 -> bytes.decodeToString(safeOffset, end)
            MODE_WINDOWS_1250 -> decodeSingleByteTable(bytes, safeOffset, safeLen, CP1250_HIGH_TABLE)
            MODE_ISO_8859_2 -> decodeSingleByteTable(bytes, safeOffset, safeLen, ISO8859_2_HIGH_TABLE)
            else -> {
                if (isValidUtf8(bytes, safeOffset, safeLen)) {
                    bytes.decodeToString(safeOffset, end)
                } else if (prefersIso8859_2OverCp1250(bytes, safeOffset, safeLen)) {
                    decodeSingleByteTable(bytes, safeOffset, safeLen, ISO8859_2_HIGH_TABLE)
                } else {
                    decodeSingleByteTable(bytes, safeOffset, safeLen, CP1250_HIGH_TABLE)
                }
            }
        }
    }

    /**
     * Transcodes raw subtitle bytes to clean UTF-8 bytes without BOM.
     * Returns a direct copy (or slice) untouched when already pure ASCII or valid UTF-8 in auto/utf-8 mode.
     */
    fun transcodeToUtf8Bytes(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
        mode: String = MODE_AUTO
    ): ByteArray {
        val safeOffset = offset.coerceIn(0, bytes.size)
        val safeLen = length.coerceIn(0, bytes.size - safeOffset)
        if (safeLen == 0) return ByteArray(0)

        val normalizedMode = normalizeMode(mode)
        val end = safeOffset + safeLen

        // Fast zero-transcode path when in auto or utf-8 mode and payload is already valid UTF-8 without BOM
        val hasBom = (safeLen >= 3 &&
            (bytes[safeOffset].toInt() and 0xFF) == 0xEF &&
            (bytes[safeOffset + 1].toInt() and 0xFF) == 0xBB &&
            (bytes[safeOffset + 2].toInt() and 0xFF) == 0xBF) ||
            (safeLen >= 2 && (
                ((bytes[safeOffset].toInt() and 0xFF) == 0xFF && (bytes[safeOffset + 1].toInt() and 0xFF) == 0xFE) ||
                ((bytes[safeOffset].toInt() and 0xFF) == 0xFE && (bytes[safeOffset + 1].toInt() and 0xFF) == 0xFF)
            ))

        if (!hasBom && (normalizedMode == MODE_AUTO || normalizedMode == MODE_UTF8) && isValidUtf8(bytes, safeOffset, safeLen)) {
            return if (safeOffset == 0 && safeLen == bytes.size) {
                bytes
            } else {
                bytes.copyOfRange(safeOffset, end)
            }
        }

        return decodeToString(bytes, safeOffset, safeLen, normalizedMode).encodeToByteArray()
    }

    private fun decodeSingleByteTable(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        highTable: CharArray
    ): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            val b = bytes[offset + i].toInt() and 0xFF
            chars[i] = if (b < 0x80) b.toChar() else highTable[b - 0x80]
        }
        return chars.concatToString()
    }

    private fun decodeUtf16(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        littleEndian: Boolean
    ): String {
        val charCount = length / 2
        val chars = CharArray(charCount)
        for (i in 0 until charCount) {
            val b0 = bytes[offset + i * 2].toInt() and 0xFF
            val b1 = bytes[offset + i * 2 + 1].toInt() and 0xFF
            val codeUnit = if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
            chars[i] = codeUnit.toChar()
        }
        return chars.concatToString()
    }

    /**
     * Heuristic discriminator between Windows-1250 and ISO-8859-2 on non-UTF-8 byte streams.
     * Bytes 0xC0..0xFF are identical in both charsets; only 0x80..0xBF differ.
     */
    private fun prefersIso8859_2OverCp1250(bytes: ByteArray, offset: Int, length: Int): Boolean {
        var cp1250Score = 0
        var iso2Score = 0
        val end = offset + length

        for (i in offset until end) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 0x80 || b >= 0xC0) continue

            // 0x80..0x9F are C1 controls in ISO-8859-2, but common Czech/Slovak letters & quotes in CP1250
            if (b in 0x80..0x9F) {
                when (b) {
                    0x8A, 0x8D, 0x8E, 0x9A, 0x9D, 0x9E -> { // Š, Ť, Ž, š, ť, ž
                        cp1250Score += 10
                        iso2Score -= 15
                    }
                    0x84, 0x85, 0x93, 0x94, 0x96, 0x97, 0x8C, 0x8F, 0x9C, 0x9F -> { // „ … “ ” – — Ś Ź ś ź
                        cp1250Score += 6
                        iso2Score -= 12
                    }
                    else -> {
                        cp1250Score += 2
                        iso2Score -= 8
                    }
                }
                continue
            }

            // 0xA0..0xBF: check word context for bytes that differ between CP1250 and ISO-8859-2
            val prevIsWord = i > offset && isLikelyWordByte(bytes[i - 1].toInt() and 0xFF)
            val nextIsWord = i + 1 < end && isLikelyWordByte(bytes[i + 1].toInt() and 0xFF)
            val inWord = prevIsWord || nextIsWord

            when (b) {
                // ISO-8859-2: Š(A9), Ť(AB), Ž(AE), š(B9), ť(BB), ž(BE), Ľ(A5), ľ(B5)
                // CP1250:     ©(A9), «(AB), ®(AE), ą(B9), »(BB), ľ(BE), Ą(A5), µ(B5)
                0xA9, 0xAB, 0xAE, 0xB5, 0xBB -> {
                    if (inWord) {
                        iso2Score += 9
                        cp1250Score -= 6
                    } else {
                        iso2Score += 2
                    }
                }
                0xB9 -> { // ISO-8859-2 'š' (extremely common in CZ/SK) vs CP1250 'ą' (Polish only)
                    if (inWord) {
                        iso2Score += 6
                    }
                }
                0xA5 -> { // ISO-8859-2 'Ľ' vs CP1250 'Ą'
                    if (inWord) {
                        iso2Score += 3
                    }
                }
                0xBE -> {
                    // ISO-8859-2 'ž' (very common in CZ/SK) vs CP1250 'ľ' (Slovak only, rare before non-vowels)
                    if (inWord) {
                        iso2Score += 2
                    }
                }
                0xBC -> {
                    // CP1250 'Ľ' vs ISO-8859-2 'ź'
                    if (inWord) {
                        cp1250Score += 2
                    }
                }
                0xA6 -> { // ISO-8859-2 'Ś' vs CP1250 '¦'
                    if (inWord) iso2Score += 5
                }
                0xB6 -> { // ISO-8859-2 'ś' vs CP1250 '¶'
                    if (inWord) iso2Score += 5
                }
            }
        }
        return iso2Score > cp1250Score
    }

    private fun isLikelyWordByte(b: Int): Boolean =
        (b in 'a'.code..'z'.code) || (b in 'A'.code..'Z'.code) || b >= 0xC0
}
