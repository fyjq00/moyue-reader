package com.moyue.reader.core.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartChapterDetectorTest {

    @Test
    fun detect_simplifiedAndTraditionalChaptersWithSpecialMarkers() {
        val text = """
            楔子
            山雨欲来风满楼，江湖传闻四起。

            第壹章 破曉
            黎明微光透入古刹，少年缓缓睁开双眼。

            正文 第2章 江湖夜雨
            “第二章的内容还没写完呢，”他笑着说道，“咱们明天再谈。”
            雨声淅淅沥沥打在青瓦上。

            番外篇 故人归
            多年以后，故人重逢于江南烟雨之中。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(4, chapters.size)
        assertEquals("楔子", chapters[0].title)
        assertEquals("第壹章 破曉", chapters[1].title)
        assertEquals("正文 第2章 江湖夜雨", chapters[2].title)
        assertEquals("番外篇 故人归", chapters[3].title)

        // Ensure dialogue quote starting with "第二章" was NOT split as a chapter
        assertTrue(chapters[2].content.contains("“第二章的内容还没写完呢，”"))
    }

    @Test
    fun detect_filtersDialogueAndSentenceFalsePositives() {
        val text = """
            第一章 初遇
            「第三章不是已经结束了么？」她疑惑地问道。
            第三章究竟发生了什么事情，没有人知道真相，大家都保持沉默。
            正文继续展开。

            第二章 再会
            又过了三年，两人再次相遇。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(2, chapters.size)
        assertEquals("第一章 初遇", chapters[0].title)
        assertEquals("第二章 再会", chapters[1].title)
        assertTrue(chapters[0].content.contains("「第三章不是已经结束了么？」"))
        assertTrue(chapters[0].content.contains("第三章究竟发生了什么事情，没有人知道真相，大家都保持沉默。"))
    }

    @Test
    fun detect_prefaceBeforeChapterOneAndDuplicateEmptyHeaders() {
        val text = """
            这是一段相当长的前言内容，用来介绍本书的创作背景与江湖世界观设定，字数超过二十个字。

            第一卷 风起
            第一章 初入江湖
            第一章 初入江湖
            少年背负长剑，踏出了山门。

            第二章 客栈风波
            客栈之内暗流涌动。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(3, chapters.size)
        assertEquals("前言", chapters[0].title)
        assertEquals("第一章 初入江湖", chapters[1].title)
        assertEquals("第二章 客栈风波", chapters[2].title)
        assertTrue(chapters[1].content.contains("少年背负长剑"))
    }

    @Test
    fun detect_customRegexOverridesDefaultPatterns() {
        val text = """
            ### 001 序幕
            第一段正文。

            ### 002 转折
            第二段正文。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text, customRegex = """^###\s+\d{3}\s+.+$""")
        assertEquals(2, chapters.size)
        assertEquals("### 001 序幕", chapters[0].title)
        assertEquals("### 002 转折", chapters[1].title)
    }

    @Test
    fun detect_secondaryNumericChaptersFallback() {
        val text = """
            1. 启程
            天还未亮，众人便已整装待发。

            2. 遇险
            行至山谷深处，忽然起了一阵大雾。

            3. 脱困
            直到午时，众人才终于走出迷雾。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(3, chapters.size)
        assertEquals("1. 启程", chapters[0].title)
        assertEquals("2. 遇险", chapters[1].title)
        assertEquals("3. 脱困", chapters[2].title)
    }

    @Test
    fun detect_noHeadings_fallsBackToAutoChunking() {
        val paragraph = "这是一段没有章节标题的纯文本小说内容，用来测试自动分节功能是否能够按段落边界稳定切分。"
        val longText = (1..120).joinToString("\n") { paragraph }

        val chapters = SmartChapterDetector.detect(longText)
        assertTrue("Expected multiple auto-chunked sections, got ${chapters.size}", chapters.size >= 2)
        assertEquals("第 1 节", chapters[0].title)
        assertEquals("第 2 节", chapters[1].title)
        assertTrue(chapters.all { it.content.isNotBlank() })
    }

    @Test
    fun detect_leadingNumericPrefixesAndMidBookTransition_keepsAllValidChapters() {
        val text = """
            1.第1章 大梦几千秋
            少年自梦中醒来，窗外细雨微寒。

            001、第1章 标题
            清晨的街巷渐渐喧闹起来。

            123 第123章 标题
            远方山岳云雾缭绕。

            (1) 第一章
            旧日盟约再起波澜。

            【12】第十二章
            夜幕降临，灯火渐次亮起。

            946.第946章 风起云涌
            历经多年修行，终于迎来决定性一战。

            第九百四十七章 还刀入鞘
            长刀归鞘，四野归于寂静。

            第九百五十章 稀客（第二更！）
            门外忽然传来一阵叩门声，来人竟是多年未见的故友。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(
            listOf(
                "1.第1章 大梦几千秋",
                "001、第1章 标题",
                "123 第123章 标题",
                "(1) 第一章",
                "【12】第十二章",
                "946.第946章 风起云涌",
                "第九百四十七章 还刀入鞘",
                "第九百五十章 稀客（第二更！）",
            ),
            chapters.map { it.title },
        )
    }

    @Test
    fun detect_rejectsRealWorldAuthorPsAndInTextChapterMentions() {
        val fakeLines = listOf(
            "第三章更新！今天儿童节，要让大家爽！兄弟们也来…",
            "第九章送到，马上第十更！www.gebiqu.com",
            "第二章马上更新！www.gebiqu.com",
            "第二章送到！兄弟们，我都说了，宅猪不会食言滴，…",
            "第二章送到，希望明天闺女麻醉科会诊顺利！www.gebiqu.com",
            "第三章有点卡文，晚点发，大家明天看吧",
            "第一章的时候我就说过这件事",
            "第五章写得不太好，今天修改了一下",
        )

        val text = buildString {
            appendLine("第一章 启程")
            appendLine("正文第一段。")
            for (line in fakeLines) {
                appendLine(line)
            }
            appendLine()
            appendLine("第二章 稀客（第二更！）")
            appendLine("正文第二段。")
        }

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(2, chapters.size)
        assertEquals("第一章 启程", chapters[0].title)
        assertEquals("第二章 稀客（第二更！）", chapters[1].title)
        for (line in fakeLines) {
            assertTrue("Expected fake line to stay in body: $line", chapters[0].content.contains(line))
        }
    }

    @Test
    fun detect_volumesAssignVolumeTitleAndPreserveOnlySubstantialVolumePrefaces() {
        val text = """
            第一卷 少年游
            第一章 初出茅庐
            少年离开山村，踏入繁华尘世。

            第二章 青衫剑影
            长街之上，风云初起。

            第二卷 剑气纵横
            这一卷讲述了主角在江南历经磨难、结识诸多豪杰、最终悟出绝世剑意的壮阔历程，全卷超过三十个字符。

            第三章 白鹤夜雨
            夜雨淋漓，白鹤楼前剑拔弩张。

            卷三 江湖路
            第四章 归隐太湖
            风波平息之后，故人泛舟太湖之上。

            第一卷 初入江湖 第一章 少年出山
            合写行也能正确拆分出卷名与章节标题。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(6, chapters.size)

        // Empty volume divider "第一卷 少年游" must NOT create a blank chapter
        assertEquals("第一章 初出茅庐", chapters[0].title)
        assertEquals("第一卷 少年游", chapters[0].volumeTitle)
        assertEquals("第二章 青衫剑影", chapters[1].title)
        assertEquals("第一卷 少年游", chapters[1].volumeTitle)

        // Volume preface >= 30 non-whitespace chars IS preserved
        assertEquals("第二卷 剑气纵横 · 卷序", chapters[2].title)
        assertEquals("第二卷 剑气纵横", chapters[2].volumeTitle)
        assertTrue(chapters[2].content.contains("壮阔历程"))
        assertEquals("第三章 白鹤夜雨", chapters[3].title)
        assertEquals("第二卷 剑气纵横", chapters[3].volumeTitle)

        // "卷三 江湖路" without preface does NOT create a blank chapter
        assertEquals("第四章 归隐太湖", chapters[4].title)
        assertEquals("卷三 江湖路", chapters[4].volumeTitle)

        // Combined single-line volume + chapter
        assertEquals("第一章 少年出山", chapters[5].title)
        assertEquals("第一卷 初入江湖", chapters[5].volumeTitle)
    }

    @Test
    fun detect_classicCoupletChapterTitlesRecognizedWhileAuthorPsStillRejected() {
        val text = """
            第一回：宴桃園豪傑三結義，斬黃巾英雄首立功
            話說天下大勢，分久必合，合久必分。
            第九章送到，马上第十更！www.gebiqu.com
            第二章送到，希望明天闺女麻醉科会诊顺利！

            第二回 张翼德怒鞭督邮，何国舅谋诛宦竖
            且說董卓字仲穎，隴西臨洮人也。

            第一百二十回：薦杜預老將獻新謀，降孫皓三分歸一統
            紛紛世事無窮盡，天數茫茫不可逃。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(
            listOf(
                "第一回：宴桃園豪傑三結義，斬黃巾英雄首立功",
                "第二回 张翼德怒鞭督邮，何国舅谋诛宦竖",
                "第一百二十回：薦杜預老將獻新謀，降孫皓三分歸一統",
            ),
            chapters.map { it.title },
        )
        assertTrue(chapters[0].content.contains("第九章送到，马上第十更！www.gebiqu.com"))
        assertTrue(chapters[0].content.contains("第二章送到，希望明天闺女麻醉科会诊顺利！"))
    }

    @Test
    fun detect_wenku8LightNovelCombinedVolumeHeaders_groupsByVolumeAndSkipsEmptyIllustrationMarkers() {
        val text = """
            ★☆★☆★☆轻小说文库(Www.WenKu8.CN)☆★☆★☆★

            <神曲奏界 红>

            第一卷 任性绯红 PROLOGUE
            　　这是第一卷的序章内容。

            第一卷 任性绯红 ACT1 FIRST JOB
            　　塔塔拉·佛隆接下了第一份委托。

            第一卷 任性绯红 ACT4 KNOCKS！
            　　带有感叹号的英文副标题也不应被误杀。

            第一卷 任性绯红 EPILOGUE
            　　事件暂告一段落。

            第一卷 任性绯红 后记
            　　作者后记说明。

            第一卷 任性绯红 插图

            第二卷 浪漫绯红 PROLOGUE
            　　第二卷序幕开启。

            第二卷 浪漫绯红 ACT 1 “SLAUGHTER”
            　　新危机降临。

            第八卷 追击绯红 SKETCH01 PERFORMANCE CRIMSON
            　　短篇素描开始。

            第八卷 追击绯红 EOILOGUE
            　　哪怕源文本把 EPILOGUE 拼成 EOILOGUE 也能归入同一卷。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(
            listOf(
                "第一卷 任性绯红" to "PROLOGUE",
                "第一卷 任性绯红" to "ACT1 FIRST JOB",
                "第一卷 任性绯红" to "ACT4 KNOCKS！",
                "第一卷 任性绯红" to "EPILOGUE",
                "第一卷 任性绯红" to "后记",
                "第二卷 浪漫绯红" to "PROLOGUE",
                "第二卷 浪漫绯红" to "ACT 1 “SLAUGHTER”",
                "第八卷 追击绯红" to "SKETCH01 PERFORMANCE CRIMSON",
                "第八卷 追击绯红" to "EOILOGUE",
            ),
            chapters.map { it.volumeTitle to it.title },
        )
    }

    @Test
    fun detect_repeatedVolumePrefixCustomSubtitles_groupsUnderSingleVolume() {
        val text = """
            第三卷 幽影之城 序幕·黄昏
            　　黄昏降临在古老的塔楼上。

            第三卷 幽影之城 幕间·钟声
            　　远处的钟声回荡。

            第三卷 幽影之城 终幕·黎明
            　　晨光刺破迷雾。
        """.trimIndent()

        val chapters = SmartChapterDetector.detect(text)
        assertEquals(
            listOf(
                "第三卷 幽影之城" to "序幕·黄昏",
                "第三卷 幽影之城" to "幕间·钟声",
                "第三卷 幽影之城" to "终幕·黎明",
            ),
            chapters.map { it.volumeTitle to it.title },
        )
    }
}

