package com.moyue.reader.core.chinese

import com.github.houbb.opencc4j.util.ZhConverterUtil
import com.github.houbb.opencc4j.util.ZhTwConverterUtil
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe OpenCC-backed Traditional <-> Simplified Chinese converter.
 *
 * Uses [ZhTwConverterUtil.toSimple] for Traditional -> Simplified conversion so both general
 * Traditional characters/phrases (`皇后與頭髮` -> `皇后与头发`) and Taiwan-specific idioms
 * (`軟體工程師` -> `软件工程师`) are handled accurately, and [ZhConverterUtil.toTraditional]
 * for Simplified -> Traditional conversion.
 * Includes a zero-allocation ASCII/non-CJK fast path and optional background dictionary warm-up.
 */
class OpenCcChineseConverter : ChineseConverter {

    override fun toSimplified(text: String): String {
        if (text.isEmpty() || !containsCjk(text)) return text
        return ZhTwConverterUtil.toSimple(text)
    }

    override fun toTraditional(text: String): String {
        if (text.isEmpty() || !containsCjk(text)) return text
        return ZhConverterUtil.toTraditional(text)
    }

    fun warmUp() {
        Companion.warmUp()
    }

    companion object {
        val instance: OpenCcChineseConverter by lazy { OpenCcChineseConverter() }

        private val warmedUp = AtomicBoolean(false)

        fun warmUp() {
            if (warmedUp.compareAndSet(false, true)) {
                Thread({
                    runCatching {
                        ZhTwConverterUtil.toSimple("繁")
                        ZhConverterUtil.toTraditional("简")
                    }
                }, "opencc-warmup").apply {
                    isDaemon = true
                    start()
                }
            }
        }

        internal fun containsCjk(text: String): Boolean {
            for (i in 0 until text.length) {
                val ch = text[i]
                if (ch in '\u3400'..'\u9FFF' ||
                    ch in '\uF900'..'\uFAFF' ||
                    Character.isHighSurrogate(ch)
                ) {
                    return true
                }
            }
            return false
        }
    }
}
