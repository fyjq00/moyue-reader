package com.moyue.reader.core.charset

import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Automatic charset detector tuned for Chinese e-books (TXT).
 *
 * Detection pipeline:
 * 1. BOM detection (UTF-8, UTF-32BE/LE, UTF-16BE/LE)
 * 2. Heuristic UTF-16 without BOM (null-byte distribution at even/odd offsets)
 * 3. Strict UTF-8 multi-byte sequence validation (including pure ASCII)
 * 4. Statistical discrimination between GB18030 (superset of GBK) and Big5
 * 5. Default fallback to GB18030
 */
class CharsetDetector {

    fun detect(file: File, sampleBytes: Int = DEFAULT_SAMPLE_BYTES): Charset =
        Companion.detect(file, sampleBytes)

    fun detect(bytes: ByteArray): Charset = Companion.detect(bytes)

    companion object {
        const val DEFAULT_SAMPLE_BYTES: Int = 64 * 1024

        private val CHARSET_GB18030: Charset = Charset.forName("GB18030")
        private val CHARSET_BIG5: Charset = Charset.forName("Big5")
        private val CHARSET_UTF_32BE: Charset = Charset.forName("UTF-32BE")
        private val CHARSET_UTF_32LE: Charset = Charset.forName("UTF-32LE")

        private const val SIMPLIFIED_HIGH_FREQ =
            "的了是在我有一这人中大为上个国以要他时来用们生到作地于出就分对成会可主发年动同工也能下过子说产种面而方后多定行学法所民得经十三之进着等部度家电力里如水化高自二理起小物现实加量都两体制机当使点从业本去把性好应开它合还因由其些然前外天政四日那社义事平形相全表间样与关各重新线内数正心反你明看原又么利比或但质气第向道命此变条只没结解问意建月公无系军很情者最立代想已通并提直题党程展五果料象员革位入常文总次品式活设及管特件长求老头基资边流路级少图山统接知较将组见计别她手角期根论运农指几九区强放决西被干做必战先回则任取据处队南给色光门即保治北造百规热领七海口东导器压志世金增争济阶油思术极交受联什认六共权收证改清己美再采转更单风切打白教速花带安场身车例真务具万每目至达走积示议声报斗完类八离华名确才科张信马节话米整空元况今集温传土许步群广石记需段研界拉林律叫且究观越织装影算低持音众书布复容儿须际商非验连断深难近矿千周委素技备半办青省列习响约支般史感劳便团往酸历市克何除消构府称太准精值号率族维划选标写存候毛亲快效斯院查江型眼王按格养易置派层片始却专状育厂京识适属圆包火住调满县局照参红细引听该铁价严"

        private const val TRADITIONAL_HIGH_FREQ =
            "這為說國會時來個們到於發動過產種後學經進著實兩體機當從開還與關點無對業頭長問現見實樣義書話氣條應將點處結題變愛誰聽讓裏寫讀覺門間電氣車馬鳥魚龍鳳風雲雨雪電雷繁體簡中文閱讀器"

        private val HIGH_FREQ_CJK: Set<Char> = HashSet<Char>(512).apply {
            SIMPLIFIED_HIGH_FREQ.forEach { add(it) }
            TRADITIONAL_HIGH_FREQ.forEach { add(it) }
        }

        private val CJK_PUNCTUATION: Set<Char> = setOf(
            '，', '。', '！', '？', '；', '：', '、', '「', '」', '『', '』',
            '“', '”', '‘', '’', '（', '）', '《', '》', '【', '】', '—', '…',
            '～', '·', '　',
        )

        fun detect(file: File, sampleBytes: Int = DEFAULT_SAMPLE_BYTES): Charset {
            if (!file.exists() || !file.isFile || sampleBytes <= 0) {
                return Charsets.UTF_8
            }
            val length = file.length()
            if (length <= 0L) {
                return Charsets.UTF_8
            }
            val toRead = minOf(length, sampleBytes.toLong()).toInt()
            val buffer = ByteArray(toRead)
            var offset = 0
            FileInputStream(file).use { input ->
                while (offset < toRead) {
                    val read = input.read(buffer, offset, toRead - offset)
                    if (read == -1) break
                    offset += read
                }
            }
            val sample = if (offset == buffer.size) buffer else buffer.copyOf(offset)
            return detect(sample)
        }

        fun detect(bytes: ByteArray): Charset {
            if (bytes.isEmpty()) {
                return Charsets.UTF_8
            }

            // 1. BOM detection (check 4-byte BOMs before 2-byte BOMs)
            detectBom(bytes)?.let { return it }

            // 2. Heuristic UTF-16 without BOM
            detectUtf16WithoutBom(bytes)?.let { return it }

            // 3. Strict UTF-8 validation (pure ASCII also returns UTF-8)
            if (isValidUtf8(bytes)) {
                return Charsets.UTF_8
            }

            // 4. GB18030 vs Big5 statistical discrimination
            val gbScore = scoreDecoded(decodeWithReplacement(bytes, CHARSET_GB18030))
            val big5Score = scoreDecoded(decodeWithReplacement(bytes, CHARSET_BIG5))

            return if (big5Score > gbScore) CHARSET_BIG5 else CHARSET_GB18030
        }

        private fun detectBom(bytes: ByteArray): Charset? {
            if (bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte()
            ) {
                return Charsets.UTF_8
            }
            if (bytes.size >= 4) {
                if (bytes[0] == 0x00.toByte() &&
                    bytes[1] == 0x00.toByte() &&
                    bytes[2] == 0xFE.toByte() &&
                    bytes[3] == 0xFF.toByte()
                ) {
                    return CHARSET_UTF_32BE
                }
                if (bytes[0] == 0xFF.toByte() &&
                    bytes[1] == 0xFE.toByte() &&
                    bytes[2] == 0x00.toByte() &&
                    bytes[3] == 0x00.toByte()
                ) {
                    return CHARSET_UTF_32LE
                }
            }
            if (bytes.size >= 2) {
                if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                    return Charsets.UTF_16BE
                }
                if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                    return Charsets.UTF_16LE
                }
            }
            return null
        }

        private fun detectUtf16WithoutBom(bytes: ByteArray): Charset? {
            if (bytes.size < 4) return null
            val limit = minOf(bytes.size, 4096)
            var evenNulls = 0
            var oddNulls = 0
            var evenCount = 0
            var oddCount = 0
            for (i in 0 until limit) {
                val isZero = bytes[i] == 0.toByte()
                if (i % 2 == 0) {
                    evenCount++
                    if (isZero) evenNulls++
                } else {
                    oddCount++
                    if (isZero) oddNulls++
                }
            }
            if (evenCount == 0 || oddCount == 0) return null

            val evenNullRatio = evenNulls.toDouble() / evenCount
            val oddNullRatio = oddNulls.toDouble() / oddCount

            if (oddNulls >= 2 && evenNulls == 0 && oddNullRatio >= 0.05) {
                return Charsets.UTF_16LE
            }
            if (evenNulls >= 2 && oddNulls == 0 && evenNullRatio >= 0.05) {
                return Charsets.UTF_16BE
            }
            if (oddNullRatio > 0.25 && evenNullRatio < 0.05) {
                return Charsets.UTF_16LE
            }
            if (evenNullRatio > 0.25 && oddNullRatio < 0.05) {
                return Charsets.UTF_16BE
            }
            return null
        }

        private fun isValidUtf8(bytes: ByteArray): Boolean {
            var i = 0
            var sawMultiByte = false
            val allowTruncatedTail = bytes.size >= 1024

            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                when {
                    b0 <= 0x7F -> {
                        i++
                    }
                    b0 in 0xC2..0xDF -> {
                        if (i + 1 >= bytes.size) {
                            return allowTruncatedTail && sawMultiByte
                        }
                        val b1 = bytes[i + 1].toInt() and 0xFF
                        if (b1 !in 0x80..0xBF) return false
                        sawMultiByte = true
                        i += 2
                    }
                    b0 in 0xE0..0xEF -> {
                        if (i + 2 >= bytes.size) {
                            // Verify available continuation bytes before tail
                            if (i + 1 < bytes.size) {
                                val b1 = bytes[i + 1].toInt() and 0xFF
                                if (!isValidUtf8SecondByte3(b0, b1)) return false
                            }
                            return allowTruncatedTail && sawMultiByte
                        }
                        val b1 = bytes[i + 1].toInt() and 0xFF
                        val b2 = bytes[i + 2].toInt() and 0xFF
                        if (!isValidUtf8SecondByte3(b0, b1) || b2 !in 0x80..0xBF) return false
                        sawMultiByte = true
                        i += 3
                    }
                    b0 in 0xF0..0xF4 -> {
                        if (i + 3 >= bytes.size) {
                            if (i + 1 < bytes.size) {
                                val b1 = bytes[i + 1].toInt() and 0xFF
                                if (!isValidUtf8SecondByte4(b0, b1)) return false
                            }
                            if (i + 2 < bytes.size) {
                                val b2 = bytes[i + 2].toInt() and 0xFF
                                if (b2 !in 0x80..0xBF) return false
                            }
                            return allowTruncatedTail && sawMultiByte
                        }
                        val b1 = bytes[i + 1].toInt() and 0xFF
                        val b2 = bytes[i + 2].toInt() and 0xFF
                        val b3 = bytes[i + 3].toInt() and 0xFF
                        if (!isValidUtf8SecondByte4(b0, b1) || b2 !in 0x80..0xBF || b3 !in 0x80..0xBF) {
                            return false
                        }
                        sawMultiByte = true
                        i += 4
                    }
                    else -> return false
                }
            }
            return true
        }

        private fun isValidUtf8SecondByte3(b0: Int, b1: Int): Boolean = when (b0) {
            0xE0 -> b1 in 0xA0..0xBF
            0xED -> b1 in 0x80..0x9F
            else -> b1 in 0x80..0xBF
        }

        private fun isValidUtf8SecondByte4(b0: Int, b1: Int): Boolean = when (b0) {
            0xF0 -> b1 in 0x90..0xBF
            0xF4 -> b1 in 0x80..0x8F
            else -> b1 in 0x80..0xBF
        }

        private fun decodeWithReplacement(bytes: ByteArray, charset: Charset): String {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
            return decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }

        private fun scoreDecoded(text: String): Double {
            if (text.isEmpty()) return 0.0
            var score = 0.0
            val len = text.length
            for (i in 0 until len) {
                val ch = text[i]
                when {
                    ch == '\uFFFD' -> score -= 50.0
                    ch in HIGH_FREQ_CJK -> score += 6.0
                    ch in CJK_PUNCTUATION -> score += 4.0
                    ch in '\u4E00'..'\u9FFF' -> score += 0.5
                    ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ' -> score += 0.05
                    ch in '\u0020'..'\u007E' -> score += 0.1
                    ch in '\u3040'..'\u30FF' || ch in '\uFF61'..'\uFF9F' -> score -= 8.0
                    ch in '\u3400'..'\u4DBF' || ch in '\uF900'..'\uFAFF' -> score -= 3.0
                    ch in '\uE000'..'\uF8FF' -> score -= 15.0
                    ch in '\u0080'..'\u024F' || ch in '\u0370'..'\u04FF' || ch in '\u2500'..'\u257F' ->
                        score -= 5.0
                    ch < ' ' -> score -= 20.0
                    else -> score -= 1.0
                }
            }
            return score
        }
    }
}
