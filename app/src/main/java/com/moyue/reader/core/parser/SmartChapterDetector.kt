package com.moyue.reader.core.parser

import java.util.regex.PatternSyntaxException

data class DetectedChapter(
    val index: Int,
    val title: String,
    val content: String,
    val depth: Int = 0,
    val volumeTitle: String? = null,
)

/**
 * Pure-Kotlin smart chapter detector supporting Simplified & Traditional Chinese,
 * English headings, custom user regexes, author PS / in-text false-positive filtering,
 * volume detection & propagation, preface extraction, consecutive empty header
 * deduplication, and paragraph-aligned auto-chunking fallback.
 */
object SmartChapterDetector {

    private const val AUTO_CHUNK_TARGET_CHARS = 4000
    private const val MIN_PREFACE_LENGTH = 20
    private const val MIN_VOLUME_PREFACE_NON_WS_CHARS = 30
    private const val MAX_HEADING_LENGTH = 48

    private val DIALOGUE_QUOTES = setOf('“', '”', '「', '『', '"', '\'')
    private val SENTENCE_END_PUNCTUATION = setOf('。', '！', '？', '；', '，')
    private val MID_SENTENCE_PUNCTUATION = setOf('。', '！', '？', '；', '，')
    private val TITLE_SEPARATORS = setOf('：', ':', '、', '-', '—', '(', '（', '【', '[', '《', '·')

    private const val NUMERAL_CHARS = "零一二三四五六七八九十百千万萬两兩〇○0-9壹貳參肆伍陸柒捌玖拾佰仟"
    private const val VOLUME_NUMERAL_CHARS = "零一二三四五六七八九十百0-9壹貳參肆伍陸柒捌玖拾"

    private const val LEADING_CHAPTER_PREFIX =
        """(?:(?:正文|VIP|ＶＩＰ)\s*|(?:【[^】]{1,12}】|\[[^\]]{1,12}\])\s*|(?:[（(]?\d{1,5}[）)]?[\.、\s:：-]+)\s*|(?:[（(]\d{1,5}[）)]\s*))?"""

    private const val CHAPTER_MARKER_CORE =
        """第\s*[$NUMERAL_CHARS]{1,9}\s*[章回节節集部篇话話幕折]"""

    private val CHINESE_CHAPTER_REGEX = Regex(
        """^${LEADING_CHAPTER_PREFIX}($CHAPTER_MARKER_CORE)(.*)$"""
    )

    private val STRICT_ZHANG_REGEX = Regex(
        """^${LEADING_CHAPTER_PREFIX}第\s*[$NUMERAL_CHARS]{1,9}\s*章.*$"""
    )

    private val VOLUME_HEADER_REGEX = Regex(
        """^(?:第\s*[$NUMERAL_CHARS]{1,6}\s*卷|卷\s*[$VOLUME_NUMERAL_CHARS]{1,4})(?:\s*[:：\-—·\s].{0,56})?$"""
    )

    private val COMBINED_VOLUME_CHAPTER_REGEX = Regex(
        """^((?:第\s*[$NUMERAL_CHARS]{1,6}\s*卷|卷\s*[$VOLUME_NUMERAL_CHARS]{1,4})(?:\s*[:：\-—·\s].{0,28}?)?)\s+(${LEADING_CHAPTER_PREFIX}${CHAPTER_MARKER_CORE}.*)$"""
    )

    /**
     * WenKu8 / light-novel style combined volume + chapter headings, e.g.:
     * `第一卷 任性绯红 PROLOGUE`, `第一卷 任性绯红 ACT1 FIRST JOB`,
     * `第八卷 追击绯红 SKETCH01 PERFORMANCE CRIMSON`, `第一卷 任性绯红 后记`.
     */
    private val COMBINED_VOLUME_LIGHTNOVEL_REGEX = Regex(
        """^((?:第\s*[$NUMERAL_CHARS]{1,6}\s*卷|卷\s*[$VOLUME_NUMERAL_CHARS]{1,4})(?:\s+[^\s]{1,20})?)\s+((?:PROLOGUE|EPILOGUE|EOILOGUE|INTERLUDE|ACT\s*[0-9lI]+|SKETCH\s*\d+|CHAPTER\s*\d+|PART\s*\d+|SCENE\s*\d+|STAGE\s*\d+|EPISODE\s*\d+|序章|序幕|序言|楔子|终章|終章|尾声|尾聲|后记|後記|番外|间章|間章|幕间|幕間|插图|插圖|特典|短篇)(?:$|[\s：:·\-—&].*))$""",
        RegexOption.IGNORE_CASE,
    )

    private val SPECIAL_MARKER_REGEX = Regex(
        """^(?:(?:楔子|序章|序言|序|前言|引子|引言|内容简介|內容簡介|尾声|尾聲|终章|終章|大结局|大結局|后记|後記)(?:$|[\s：:].*)|番外(?:篇|[\s：:\d一二三四五六七八九十]*)(?:$|[\s：:].*))$"""
    )

    private val ENGLISH_CHAPTER_REGEX = Regex(
        """^(?:(?:Chapter|CHAPTER)\b.*|(?:Prologue|PROLOGUE|Epilogue|EPILOGUE)(?:\b.*)?|(?:Part|PART)(?:\s+(?:\d+|[IVXLCDM]+)\b.*|$))$"""
    )

    private val NUMERIC_DOT_REGEX = Regex("""^\d{1,4}[\.、\s]+\S.{0,36}$""")
    private val NUMERIC_BRACKET_REGEX = Regex("""^[（(【\[]?\d{1,4}[）)】\]]\s*\S.{0,36}$""")

    private val TRAILING_BRACKET_SUFFIX_REGEX = Regex(
        """(?:\s*(?:（[^）]*）|\([^)]*\)|【[^】]*】|\[[^\]]*\]))+\s*$"""
    )

    private val WATERMARK_TOKENS = listOf(
        "http://", "https://", "www.", ".com", ".net", ".org", ".cn", ".cc", ".la", ".io",
        "笔趣阁", "筆趣閣", "起点中文", "起點中文", "纵横中文", "縱橫中文", "晋江文学", "晉江文學",
    )

    private val ANYWHERE_PS_KEYWORDS = listOf(
        "求月票", "求订阅", "求訂閱", "求推荐", "求推薦", "求收藏", "求打赏", "求打賞", "求票",
        "马上第", "馬上第", "食言", "会诊", "會診", "请假", "請假",
        "更新！", "更新!", "送到！", "送到!", "送到，", "送到,", "马上更新", "馬上更新",
    )

    /** Unambiguous author update/announcement prefixes rejected even after a space/colon separator. */
    private val STRICT_PS_PREFIXES = listOf(
        "更新", "已更", "马上更新", "馬上更新", "马上第", "馬上第", "送到", "奉上",
        "已发", "已發", "加更", "补更", "補更", "推迟", "推遲", "晚点", "晚點",
        "请假", "請假", "抱歉", "对不起", "對不起",
        "求月票", "求订阅", "求訂閱", "求推荐", "求推薦", "求打赏", "求打賞", "求收藏",
    )

    /** Prose/chatter continuations only rejected when glued directly after 第X章 without a title separator. */
    private val NO_SEPARATOR_PROSE_PREFIXES = listOf(
        "马上", "馬上", "来了", "來了", "发了", "發了", "爆发", "爆發",
        "感谢", "感謝", "谢谢", "謝謝", "兄弟", "大家", "各位",
        "今天", "明天", "昨天", "有点", "有點", "写得", "寫得",
        "时候", "時候", "提到", "说过", "說過", "讲到", "講到", "的",
    )

    private val PROSE_PARTICLE_FOLLOWERS = listOf(
        "里提到", "中提到", "裡提到", "里说", "中说", "裡說", "里写", "中写", "裡寫",
        "里讲", "中讲", "裡講", "里，", "中，", "裡，",
    )

    private enum class MarkerKind {
        CHAPTER,
        VOLUME,
        VOLUME_AND_CHAPTER,
    }

    private data class DetectedMarker(
        val lineIndex: Int,
        val kind: MarkerKind,
        val title: String,
        val volumeTitle: String? = null,
    )

    fun detect(text: String, customRegex: String? = null): List<DetectedChapter> {
        if (text.isBlank()) return emptyList()
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        return detect(normalized.split('\n'), customRegex)
    }

    fun detect(lines: List<String>, customRegex: String? = null): List<DetectedChapter> {
        if (lines.isEmpty()) return emptyList()

        val compiledCustom = compileCustomRegex(customRegex)
        val markers: List<DetectedMarker> = if (compiledCustom != null) {
            detectWithCustomRegex(lines, compiledCustom)
        } else {
            val primary = detectPrimary(lines)
            if (primary.size >= 2) {
                primary
            } else {
                val secondary = detectSecondaryNumeric(lines)
                if (secondary.size >= 3) {
                    secondary
                } else {
                    primary
                }
            }
        }

        if (markers.isEmpty()) {
            return chunkByParagraphs(lines)
        }

        val normalizedMarkers = splitRepeatedVolumePrefixMarkers(markers)
        return buildChaptersFromMarkers(lines, normalizedMarkers)
    }

    private fun compileCustomRegex(customRegex: String?): Regex? {
        if (customRegex.isNullOrBlank()) return null
        return try {
            Regex(customRegex.trim())
        } catch (_: PatternSyntaxException) {
            null
        }
    }

    private fun detectWithCustomRegex(lines: List<String>, regex: Regex): List<DetectedMarker> {
        val markers = mutableListOf<DetectedMarker>()
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || trimmed.length > 80) continue
            if (isDialogueStart(trimmed)) continue
            if (regex.containsMatchIn(trimmed)) {
                markers.add(
                    DetectedMarker(
                        lineIndex = i,
                        kind = MarkerKind.CHAPTER,
                        title = trimmed,
                    )
                )
            }
        }
        return markers
    }

    private fun detectPrimary(lines: List<String>): List<DetectedMarker> {
        val markers = mutableListOf<DetectedMarker>()
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            if (isDialogueStart(trimmed)) continue

            // 1. Combined single-line volume + chapter (e.g. "第一卷 初入江湖 第一章 少年出山")
            val combinedMatch = COMBINED_VOLUME_CHAPTER_REGEX.matchEntire(trimmed)
            if (combinedMatch != null) {
                val volumePart = combinedMatch.groupValues[1]
                    .trim()
                    .trimEnd('：', ':', '-', '—', '·')
                    .trim()
                val chapterPart = combinedMatch.groupValues[2].trim()
                val chapterMatch = CHINESE_CHAPTER_REGEX.matchEntire(chapterPart)
                if (volumePart.isNotEmpty() &&
                    volumePart.length <= MAX_HEADING_LENGTH &&
                    chapterPart.length <= MAX_HEADING_LENGTH &&
                    chapterMatch != null &&
                    !isVolumeFalsePositive(volumePart) &&
                    !isChineseChapterFalsePositive(chapterPart, chapterMatch.groupValues[2])
                ) {
                    markers.add(
                        DetectedMarker(
                            lineIndex = i,
                            kind = MarkerKind.VOLUME_AND_CHAPTER,
                            title = chapterPart,
                            volumeTitle = volumePart,
                        )
                    )
                    continue
                }
            }

            // 1b. Light-novel / WenKu8 combined volume + chapter (e.g. "第一卷 任性绯红 ACT1 FIRST JOB", "第一卷 任性绯红 后记")
            val lnCombinedMatch = COMBINED_VOLUME_LIGHTNOVEL_REGEX.matchEntire(trimmed)
            if (lnCombinedMatch != null && trimmed.length <= 68) {
                val volumePart = lnCombinedMatch.groupValues[1]
                    .trim()
                    .trimEnd('：', ':', '-', '—', '·')
                    .trim()
                val chapterPart = lnCombinedMatch.groupValues[2].trim()
                if (volumePart.isNotEmpty() &&
                    chapterPart.isNotEmpty() &&
                    !isVolumeFalsePositive(volumePart) &&
                    !containsUrlOrWatermark(trimmed) &&
                    !containsAnywherePsKeyword(trimmed)
                ) {
                    markers.add(
                        DetectedMarker(
                            lineIndex = i,
                            kind = MarkerKind.VOLUME_AND_CHAPTER,
                            title = chapterPart,
                            volumeTitle = volumePart,
                        )
                    )
                    continue
                }
            }

            // 2. Standalone volume header (e.g. "第一卷 少年游", "卷三 江湖路")
            if (trimmed.length <= 64 &&
                VOLUME_HEADER_REGEX.matches(trimmed) &&
                !isVolumeFalsePositive(trimmed)
            ) {
                markers.add(
                    DetectedMarker(
                        lineIndex = i,
                        kind = MarkerKind.VOLUME,
                        title = trimmed,
                        volumeTitle = trimmed,
                    )
                )
                continue
            }

            // 3. Chinese chapter header with optional leading number / tag prefix
            if (trimmed.length <= MAX_HEADING_LENGTH) {
                val chapterMatch = CHINESE_CHAPTER_REGEX.matchEntire(trimmed)
                if (chapterMatch != null) {
                    if (!isChineseChapterFalsePositive(trimmed, chapterMatch.groupValues[2])) {
                        markers.add(
                            DetectedMarker(
                                lineIndex = i,
                                kind = MarkerKind.CHAPTER,
                                title = trimmed,
                            )
                        )
                    }
                    continue
                }
            }

            // 4. Special marker ("楔子", "序章", "番外篇", etc.)
            if (trimmed.length <= 45 &&
                SPECIAL_MARKER_REGEX.matches(trimmed) &&
                !isCommonFalsePositive(trimmed)
            ) {
                markers.add(
                    DetectedMarker(
                        lineIndex = i,
                        kind = MarkerKind.CHAPTER,
                        title = trimmed,
                    )
                )
                continue
            }

            // 5. English chapter heading
            if (trimmed.length <= MAX_HEADING_LENGTH &&
                ENGLISH_CHAPTER_REGEX.matches(trimmed) &&
                !isCommonFalsePositive(trimmed)
            ) {
                markers.add(
                    DetectedMarker(
                        lineIndex = i,
                        kind = MarkerKind.CHAPTER,
                        title = trimmed,
                    )
                )
            }
        }
        return markers
    }

    private fun detectSecondaryNumeric(lines: List<String>): List<DetectedMarker> {
        val markers = mutableListOf<DetectedMarker>()
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            if (isDialogueStart(trimmed)) continue
            val matched = NUMERIC_DOT_REGEX.matches(trimmed) || NUMERIC_BRACKET_REGEX.matches(trimmed)
            if (!matched) continue
            if (isCommonFalsePositive(trimmed)) continue
            markers.add(
                DetectedMarker(
                    lineIndex = i,
                    kind = MarkerKind.CHAPTER,
                    title = trimmed,
                )
            )
        }
        return markers
    }

    private fun isDialogueStart(trimmed: String): Boolean =
        trimmed.isNotEmpty() && trimmed[0] in DIALOGUE_QUOTES

    private fun containsUrlOrWatermark(trimmed: String): Boolean {
        val lower = trimmed.lowercase()
        return WATERMARK_TOKENS.any { token -> lower.contains(token) }
    }

    private fun containsAnywherePsKeyword(trimmed: String): Boolean =
        ANYWHERE_PS_KEYWORDS.any { trimmed.contains(it) }

    private fun stripTrailingBracketSuffixes(trimmed: String): String =
        trimmed.replace(TRAILING_BRACKET_SUFFIX_REGEX, "").trimEnd()

    private fun hasMidLineSentencePunctuation(text: String): Boolean {
        for (idx in 0 until text.length - 1) {
            if (text[idx] in MID_SENTENCE_PUNCTUATION) {
                val remainder = text.substring(idx + 1)
                if (remainder.any { !it.isWhitespace() }) {
                    return true
                }
            }
        }
        return false
    }

    private fun hasInnerClausePunctuationInSuffix(trimmed: String): Boolean {
        val suffixMatch = TRAILING_BRACKET_SUFFIX_REGEX.find(trimmed) ?: return false
        val suffix = suffixMatch.value
        return suffix.any { it == '，' || it == '。' || it == '；' }
    }

    private fun isVolumeFalsePositive(trimmed: String): Boolean {
        if (containsUrlOrWatermark(trimmed)) return true
        if (containsAnywherePsKeyword(trimmed)) return true
        if (hasInnerClausePunctuationInSuffix(trimmed)) return true
        val stripped = stripTrailingBracketSuffixes(trimmed)
        if (hasMidLineSentencePunctuation(stripped)) return true
        val lastChar = stripped.lastOrNull() ?: return false
        return lastChar in SENTENCE_END_PUNCTUATION
    }

    private fun isCommonFalsePositive(trimmed: String): Boolean {
        if (containsUrlOrWatermark(trimmed)) return true
        if (containsAnywherePsKeyword(trimmed)) return true
        if (hasInnerClausePunctuationInSuffix(trimmed)) return true
        val stripped = stripTrailingBracketSuffixes(trimmed)
        if (hasMidLineSentencePunctuation(stripped)) return true
        val lastChar = stripped.lastOrNull() ?: return false
        if (lastChar !in SENTENCE_END_PUNCTUATION) return false
        if (lastChar == '。' || lastChar == '，' || lastChar == '；') return true
        return !(stripped.length <= 24 && STRICT_ZHANG_REGEX.matches(stripped))
    }

    private fun isChineseChapterFalsePositive(trimmed: String, rawRemainder: String): Boolean {
        if (containsUrlOrWatermark(trimmed)) return true
        if (containsAnywherePsKeyword(trimmed)) return true

        val afterMarker = rawRemainder.trimStart()
        val hasSeparator = rawRemainder.isEmpty() ||
            rawRemainder[0].isWhitespace() ||
            rawRemainder[0] in TITLE_SEPARATORS
        val afterSeparator = afterMarker.trimStart('：', ':', '、', '-', '—', '·', ' ', '\t', '\u3000')

        if (STRICT_PS_PREFIXES.any {
                afterMarker.startsWith(it) || afterSeparator.startsWith(it)
            }
        ) {
            return true
        }

        if (!hasSeparator && NO_SEPARATOR_PROSE_PREFIXES.any { afterMarker.startsWith(it) }) {
            return true
        }

        if (!hasSeparator && (
                afterMarker.startsWith("里") ||
                    afterMarker.startsWith("裡") ||
                    afterMarker.startsWith("中")
                )
        ) {
            return true
        }
        if (afterMarker == "里" || afterMarker == "裡" || afterMarker == "中" ||
            PROSE_PARTICLE_FOLLOWERS.any { afterMarker.startsWith(it) }
        ) {
            return true
        }

        if (hasInnerClausePunctuationInSuffix(trimmed)) return true
        val stripped = stripTrailingBracketSuffixes(trimmed)
        if (hasMidLineSentencePunctuation(stripped)) {
            if (!isClassicCoupletTitle(hasSeparator, afterSeparator, stripped)) {
                return true
            }
        }

        val lastChar = stripped.lastOrNull() ?: return false
        if (lastChar !in SENTENCE_END_PUNCTUATION) return false
        if (lastChar == '。' || lastChar == '，' || lastChar == '；') return true
        return !(stripped.length <= 24 && STRICT_ZHANG_REGEX.matches(stripped))
    }

    /**
     * Recognizes traditional Chinese couplet chapter titles such as
     * `第一回：宴桃園豪傑三結義，斬黃巾英雄首立功` or `第一回 灵根育孕源流出，心性修持大道生`:
     * - Must have a proper title separator after `第X回/章`
     * - Total stripped length <= 42
     * - Zero hard sentence punctuation (`。`, `！`, `？`, `；`)
     * - Exactly one comma (`，` or `,`) splitting two concise balanced clauses (each 2..16 chars)
     */
    private fun isClassicCoupletTitle(
        hasSeparator: Boolean,
        afterSeparator: String,
        strippedFull: String,
    ): Boolean {
        if (!hasSeparator || strippedFull.length > 42) return false
        val titleBody = stripTrailingBracketSuffixes(afterSeparator).trim()
        if (titleBody.isEmpty()) return false
        if (titleBody.any { it == '。' || it == '！' || it == '？' || it == '；' || it == '!' || it == '?' }) {
            return false
        }
        var commaIndex = -1
        var commaCount = 0
        for (i in titleBody.indices) {
            if (titleBody[i] == '，' || titleBody[i] == ',') {
                commaIndex = i
                commaCount++
            }
        }
        if (commaCount != 1) return false
        val left = titleBody.substring(0, commaIndex).trim()
        val right = titleBody.substring(commaIndex + 1).trim()
        return left.length in 2..16 && right.length in 2..16
    }

    /**
     * Promotes `VOLUME` markers that repeat the same `第X卷 <卷名>` prefix as neighboring
     * `VOLUME_AND_CHAPTER` or `VOLUME` markers into `VOLUME_AND_CHAPTER` so all chapters
     * in that volume stay cleanly grouped under one shared volume header.
     */
    private fun splitRepeatedVolumePrefixMarkers(
        markers: List<DetectedMarker>,
    ): List<DetectedMarker> {
        if (markers.size < 2) return markers
        val out = markers.toMutableList()

        // Pass 1: Collect all known volume prefixes from VOLUME_AND_CHAPTER markers and
        // promote any VOLUME marker that starts with "<knownVolume> <subtitle>".
        val knownVolumes = out
            .asSequence()
            .filter { it.kind == MarkerKind.VOLUME_AND_CHAPTER && !it.volumeTitle.isNullOrBlank() }
            .map { it.volumeTitle!! }
            .toSet()
        if (knownVolumes.isNotEmpty()) {
            for (idx in out.indices) {
                val m = out[idx]
                if (m.kind != MarkerKind.VOLUME) continue
                val matchedVol = knownVolumes.firstOrNull { vol ->
                    m.title.startsWith(vol) &&
                        m.title.length > vol.length &&
                        m.title[vol.length].isWhitespace()
                }
                if (matchedVol != null) {
                    val remainder = m.title.substring(matchedVol.length).trim()
                    if (remainder.isNotEmpty()) {
                        out[idx] = m.copy(
                            kind = MarkerKind.VOLUME_AND_CHAPTER,
                            title = remainder,
                            volumeTitle = matchedVol,
                        )
                    }
                }
            }
        }

        // Pass 2: Group consecutive remaining VOLUME markers sharing the same first 2 tokens ("第X卷 卷名").
        var i = 0
        while (i < out.size) {
            if (out[i].kind != MarkerKind.VOLUME) {
                i++
                continue
            }
            var j = i
            while (j < out.size && out[j].kind == MarkerKind.VOLUME) {
                j++
            }
            if (j - i >= 2) {
                var runStart = i
                while (runStart < j) {
                    val tokens = out[runStart].title.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                    if (tokens.size < 3) {
                        runStart++
                        continue
                    }
                    val candidatePrefix = "${tokens[0]} ${tokens[1]}"
                    var runEnd = runStart + 1
                    while (runEnd < j) {
                        val nextTokens = out[runEnd].title.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                        if (nextTokens.size >= 3 && "${nextTokens[0]} ${nextTokens[1]}" == candidatePrefix) {
                            runEnd++
                        } else {
                            break
                        }
                    }
                    if (runEnd - runStart >= 2) {
                        for (k in runStart until runEnd) {
                            val m = out[k]
                            val remainder = m.title.removePrefix(candidatePrefix).trim()
                            if (remainder.isNotEmpty()) {
                                out[k] = m.copy(
                                    kind = MarkerKind.VOLUME_AND_CHAPTER,
                                    title = remainder,
                                    volumeTitle = candidatePrefix,
                                )
                            }
                        }
                    }
                    runStart = runEnd
                }
            }
            i = j
        }
        return out
    }

    private fun isMetadataOrWatermarkHeaderLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase()
        if (containsUrlOrWatermark(trimmed)) return true
        if (lower.contains("轻小说文库") || lower.contains("輕小說文庫") || lower.contains("wenku8")) {
            return true
        }
        if (Regex("""^[★☆═=─\-*·•\s]+$""").matches(trimmed)) return true
        if (Regex("""^(?:书名|書名|作者|著|译者|譯者|插画|插畫|简介|簡介|内容简介|內容簡介)\s*[:：].*$""").matches(trimmed)) {
            return true
        }
        if (Regex("""^[<《〈][^>》〉]{1,40}[>》〉]$""").matches(trimmed)) {
            return true
        }
        return false
    }

    private fun buildChaptersFromMarkers(
        lines: List<String>,
        markers: List<DetectedMarker>,
    ): List<DetectedChapter> {
        val result = mutableListOf<DetectedChapter>()
        var nextIndex = 0
        var currentVolumeTitle: String? = null

        // Check preface before first marker (ignore pure header/watermark/title blocks)
        val firstMarkerLine = markers.first().lineIndex
        if (firstMarkerLine > 0) {
            val prefaceLines = trimAndCollapseBlankLines(lines.subList(0, firstMarkerLine))
            val meaningfulPrefaceText = prefaceLines
                .filterNot { isMetadataOrWatermarkHeaderLine(it) }
                .joinToString("\n")
            if (meaningfulPrefaceText.length >= MIN_PREFACE_LENGTH) {
                val prefaceText = prefaceLines.joinToString("\n")
                result.add(
                    DetectedChapter(
                        index = nextIndex++,
                        title = "前言",
                        content = prefaceText,
                        volumeTitle = null,
                    )
                )
            }
        }

        for (i in markers.indices) {
            val marker = markers[i]
            val start = marker.lineIndex
            val end = if (i + 1 < markers.size) markers[i + 1].lineIndex else lines.size
            val bodyLines = trimAndCollapseBlankLines(lines.subList(start + 1, end))

            when (marker.kind) {
                MarkerKind.VOLUME -> {
                    currentVolumeTitle = marker.volumeTitle
                    val nonWsChars = bodyLines.sumOf { line -> line.count { !it.isWhitespace() } }
                    if (nonWsChars >= MIN_VOLUME_PREFACE_NON_WS_CHARS) {
                        val content = buildString {
                            append(marker.title)
                            append('\n')
                            append(bodyLines.joinToString("\n"))
                        }
                        result.add(
                            DetectedChapter(
                                index = nextIndex++,
                                title = "${marker.title} · 卷序",
                                content = content,
                                volumeTitle = currentVolumeTitle,
                            )
                        )
                    }
                }

                MarkerKind.VOLUME_AND_CHAPTER -> {
                    currentVolumeTitle = marker.volumeTitle
                    if (bodyLines.isEmpty() && i + 1 < markers.size) {
                        continue
                    }
                    val content = if (bodyLines.isEmpty()) {
                        marker.title
                    } else {
                        buildString {
                            append(marker.title)
                            append('\n')
                            append(bodyLines.joinToString("\n"))
                        }
                    }
                    result.add(
                        DetectedChapter(
                            index = nextIndex++,
                            title = marker.title,
                            content = content,
                            volumeTitle = currentVolumeTitle,
                        )
                    )
                }

                MarkerKind.CHAPTER -> {
                    // Deduplicate consecutive empty chapter headers
                    if (bodyLines.isEmpty() && i + 1 < markers.size) {
                        continue
                    }
                    val content = if (bodyLines.isEmpty()) {
                        marker.title
                    } else {
                        buildString {
                            append(marker.title)
                            append('\n')
                            append(bodyLines.joinToString("\n"))
                        }
                    }
                    result.add(
                        DetectedChapter(
                            index = nextIndex++,
                            title = marker.title,
                            content = content,
                            volumeTitle = currentVolumeTitle,
                        )
                    )
                }
            }
        }

        return result
    }

    private fun chunkByParagraphs(lines: List<String>): List<DetectedChapter> {
        val cleanedLines = trimAndCollapseBlankLines(lines)
        if (cleanedLines.isEmpty()) return emptyList()

        val result = mutableListOf<DetectedChapter>()
        val currentChunk = StringBuilder()
        var chapterNumber = 1

        fun flushChunk() {
            val text = currentChunk.toString().trim('\n')
            if (text.isNotEmpty()) {
                result.add(
                    DetectedChapter(
                        index = chapterNumber - 1,
                        title = "第 $chapterNumber 节",
                        content = text,
                    )
                )
                chapterNumber++
            }
            currentChunk.setLength(0)
        }

        for (line in cleanedLines) {
            if (line.length > AUTO_CHUNK_TARGET_CHARS) {
                if (currentChunk.isNotEmpty()) {
                    flushChunk()
                }
                var offset = 0
                while (offset < line.length) {
                    val maxEnd = minOf(offset + AUTO_CHUNK_TARGET_CHARS, line.length)
                    var splitEnd = maxEnd
                    if (maxEnd < line.length) {
                        val searchStart = maxOf(offset + AUTO_CHUNK_TARGET_CHARS / 2, offset)
                        for (pos in maxEnd downTo searchStart) {
                            if (line[pos - 1] in SENTENCE_END_PUNCTUATION) {
                                splitEnd = pos
                                break
                            }
                        }
                    }
                    currentChunk.append(line, offset, splitEnd)
                    flushChunk()
                    offset = splitEnd
                }
                continue
            }

            val additionLength = if (currentChunk.isEmpty()) line.length else line.length + 1
            if (currentChunk.isNotEmpty() && currentChunk.length + additionLength > AUTO_CHUNK_TARGET_CHARS) {
                flushChunk()
            }
            if (currentChunk.isNotEmpty()) {
                currentChunk.append('\n')
            }
            currentChunk.append(line)
        }

        if (currentChunk.isNotEmpty()) {
            flushChunk()
        }

        return result
    }

    internal fun trimAndCollapseBlankLines(lines: List<String>): List<String> {
        if (lines.isEmpty()) return emptyList()
        var firstNonBlank = 0
        while (firstNonBlank < lines.size && lines[firstNonBlank].isBlank()) {
            firstNonBlank++
        }
        if (firstNonBlank == lines.size) return emptyList()

        var lastNonBlank = lines.size - 1
        while (lastNonBlank >= firstNonBlank && lines[lastNonBlank].isBlank()) {
            lastNonBlank--
        }

        val out = ArrayList<String>(lastNonBlank - firstNonBlank + 1)
        var consecutiveBlank = 0
        for (i in firstNonBlank..lastNonBlank) {
            val line = lines[i].trimEnd()
            if (line.isBlank()) {
                consecutiveBlank++
                if (consecutiveBlank <= 1) {
                    out.add("")
                }
            } else {
                consecutiveBlank = 0
                out.add(line)
            }
        }
        return out
    }
}
