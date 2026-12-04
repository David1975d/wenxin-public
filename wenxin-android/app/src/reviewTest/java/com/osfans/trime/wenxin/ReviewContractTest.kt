/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.encodeToString

class ReviewContractTest : StringSpec({
    "related titles with reused evidence count once while independent mentions remain" {
        val sources = (1..6).map { InputFragment(it.toString(), it.toLong(), "记录$it") }
        val strongest = ExpressionWord("老师签字", sources.take(3), 1)
        val repeated = ExpressionWord("找老师签字确认", sources.subList(1,4), 1)
        val independent = ExpressionWord("另一份材料找老师签字", sources.takeLast(2), 1)
        distinctFrequentTopics(listOf(strongest, repeated, independent)) shouldBe listOf(strongest, independent)
    }
    "word order changes do not inflate frequent expression counts" {
        val originals = listOf(
            InputFragment("one", 1000, "library event planning"),
            InputFragment("two", 2000, "planning event library"),
            InputFragment("three", 3000, "event library planning"),
        )
        expressionInsights(originals).words shouldBe emptyList()
        val independent = InputFragment("four", 4000, "library event postponed")
        expressionInsights(originals + independent).words.single().sources.map { it.id }.toSet() shouldBe setOf("three", "four")
    }
    "frequent entries keep the full compound name" {
        val first = InputFragment("first", 1000, "午饭买了酱香饼")
        val second = InputFragment("second", 2000, "酱香饼留到晚上吃")
        val words = expressionInsights(listOf(first, second)).words
        words.single { it.word == "酱香饼" }.sources.toSet() shouldBe setOf(first, second)
        words.any { it.word == "香饼" } shouldBe false
    }
    "compound suffix cannot reappear through a companion title" {
        val entries = listOf(
            InputFragment("a", 1000, "午饭吃了酱香饼和羊肉"),
            InputFragment("b", 2000, "晚上想买酱香饼和羊肉"),
            InputFragment("c", 3000, "明早也吃酱香饼"),
        )
        val words = expressionInsights(entries).words.map { it.word }
        words.filter { "酱香饼" in it } shouldBe listOf("酱香饼")
        words.any { "香饼" in it.replace("酱香饼", "") } shouldBe false
    }
    "nearby reformulations need neither backspaces nor identical wording" {
        val first = InputFragment("a", 60_000, "这个任务对于我来说稍显困难")
        val second = InputFragment("b", 120_000, "我觉得我不能太能胜任这个任务")
        val third = InputFragment("c", 180_000, "我经验不足，或许还得别人从中协助")
        val unrelated = InputFragment("d", 181_000, "明天去图书馆借一本文学书")
        val late = InputFragment("e", 480_000, "这次任务可能还需要协助")
        revisionCandidates(listOf(first, second, third, unrelated, late)).single().versions shouldBe
            listOf(first.text, second.text, third.text)
    }
    "a repeated topic can have different wording in its original fragments" {
        val first = InputFragment("first", 1000, "library opening event")
        val second = InputFragment("second", 2000, "library near event")
        val repeated = expressionInsights(listOf(first, second)).words.single()
        repeated.sources.toSet() shouldBe setOf(first, second)
        repeated.word shouldBe second.text
    }
    "frequent expressions distinguish recognition contexts and reject single-fragment repetitions" {
        val event = InputFragment("event", 1000, "识别这起事件")
        val risk = InputFragment("risk", 2000, "识别潜在风险")
        val image = InputFragment("image", 3000, "识别这张图片")
        val spelling = InputFragment("spelling", 4000, "水獭，水獭")
        val google = InputFragment("google", 5000, "谷歌发布新品")
        val alias = InputFragment("alias", 6000, "关注 Google 搜索")
        val words = expressionInsights(listOf(event, risk, image, spelling, google, alias)).words.associateBy { it.word }
        words.getValue("识别事件或风险").sources.toSet() shouldBe setOf(event, risk)
        words.containsKey("水獭") shouldBe false
        words.getValue("谷歌").sources.toSet() shouldBe setOf(google, alias)
    }
    "frequent words only link fragments with shared nearby context" {
        val matching = listOf(
            InputFragment("one", 1000, "game design prototype"),
            InputFragment("two", 2000, "game design feedback"),
        )
        val unrelated = InputFragment("three", 3000, "game tournament results. Design notes.")
        expressionInsights(matching + unrelated).words.single().word shouldBe "game design"
        expressionInsights(matching + unrelated).words.single().sources.toSet() shouldBe matching.toSet()
        expressionInsights(listOf(matching.first(), unrelated)).words.isEmpty() shouldBe true
    }
    "a continuation beyond ninety seconds keeps originals and drops a topic switch" {
        val opening = InputFragment("opening", 1000, "明天有面试，我有些不知所错。")
        val detail = InputFragment("detail", 121000, "尤其是解释项目的那一段。")
        val other = InputFragment("other", 122000, "对了，明天要买牛奶。")
        val expression = expressionInsights(listOf(other, detail, opening)).longest!!
        expression.parts shouldBe listOf(opening, detail)
        expression.reading shouldBe "明天有面试，我有些不知所措。\n尤其是解释项目的那一段。"
    }
    val date = "2026-11-01"
    val fragments = listOf(InputFragment("a", 1, "今天整理了简历。"), InputFragment("b", 2, "还在考虑面试时如何解释项目。"))
    val valid = DailyReview(date, listOf(ReviewItem("整理简历", listOf(ReviewEvidence("a", "整理了简历")))), emptyList(), "整理的投入也值得被记住。")
    "review and summary can each cite more than five original fragments" {
        val parts = (1..7).map { InputFragment("source-$it", it.toLong(), "访谈安排第${it}次调整") }
        val evidence = parts.map { ReviewEvidence(it.id, it.text) }
        val review = valid.copy(
            activities = emptyList(),
            focuses = listOf(ReviewItem("你多次调整访谈安排。", evidence)),
            summaryParagraphs = listOf("你多次调整访谈安排。"),
            summaryEvidence = listOf(evidence),
        )
        ReviewContract.validate(review, date, parts)
        shouldThrowAny {
            ReviewContract.validate(review.copy(summaryEvidence = listOf(listOf(ReviewEvidence("source-1", "从未出现")))), date, parts)
        }
    }
    "supplementing references preserves the original review and excludes duplicates" {
        val more = InputFragment("c", 3, "我补齐了简历里的项目记录。")
        val sources = fragments + more
        val adjacent = """{"activities":[[{"id":"a","quote":"整理了简历"},{"id":"c","quote":"补齐了简历里的项目记录"}]],"focuses":[]}"""
        val supplemented = ReviewClient.mergeEvidence(adjacent, valid, sources)
        supplemented.copy(activities = valid.activities) shouldBe valid
        supplemented.activities.single().text shouldBe valid.activities.single().text
        supplemented.activities.single().evidence.size shouldBe 2
        shouldThrowAny {
            ReviewClient.mergeEvidence(adjacent.replace("补齐了简历里的项目记录", "已发送简历"), valid, sources)
        }
    }
    "valid review keeps exact evidence" { ReviewContract.validate(valid, date, fragments) }
    "legacy stored reviews remain readable without paragraphs" {
        val legacy = """{"date":"2026-11-01","activities":[],"focuses":[],"encouragement":"慢慢来。"}"""
        ReviewContract.json.decodeFromString<DailyReview>(legacy).summaryParagraphs shouldBe emptyList()
    }
    "evidence-backed reviews may exceed previous item and prose caps" {
        val evidence = listOf(ReviewEvidence("a", "整理了简历"))
        val focusEvidence = evidence + ReviewEvidence("b", "如何解释项目")
        val review = valid.copy(
            activities = List(7) { ReviewItem("整理简历" + "字".repeat(170), evidence) },
            focuses = List(5) { ReviewItem("关注面试表达", focusEvidence) },
            summaryParagraphs = List(4) { "字".repeat(230) },
        )
        ReviewContract.validate(review, date, fragments)
    }
    "long commits retain all content and never split a surrogate pair" {
        val original = "字".repeat(999) + "😀" + "\n" + "句。".repeat(2100)
        val chunks = splitLongCommit(original)
        chunks.joinToString("") shouldBe original
        chunks.all { it.length <= 1000 && !Character.isLowSurrogate(it.first()) && !Character.isHighSurrogate(it.last()) } shouldBe true
    }
    "invented evidence id rejected" {
        shouldThrowAny { ReviewContract.validate(valid.copy(activities = listOf(ReviewItem("整理简历", listOf(ReviewEvidence("unknown", "整理了简历"))))), date, fragments) }
    }
    "rewritten quote rejected" {
        shouldThrowAny { ReviewContract.validate(valid.copy(activities = listOf(ReviewItem("整理简历", listOf(ReviewEvidence("a", "完成了简历"))))), date, fragments) }
    }
    "focus cannot repeat one source as multiple evidence" {
        val item = ReviewItem("简历", listOf(ReviewEvidence("a", "简历"), ReviewEvidence("a", "简历")))
        shouldThrowAny { ReviewContract.validate(valid.copy(focuses = listOf(item)), date, fragments) }
    }
    "date mismatch rejected" { shouldThrowAny { ReviewContract.validate(valid.copy(date = "2026-11-02"), date, fragments) } }
    "duplicate input fragments do not establish focus" {
        val repeated = fragments + InputFragment("c", 3, fragments[0].text)
        val item = ReviewItem("简历", listOf(ReviewEvidence("a", "简历"), ReviewEvidence("c", "简历")))
        shouldThrowAny { ReviewContract.validate(valid.copy(focuses = listOf(item)), date, repeated) }
    }
    "insufficient evidence may yield empty arrays" {
        ReviewContract.validate(DailyReview(date, emptyList(), emptyList(), "片段不足以拼出完整的一天。"), date, fragments)
    }
    "a completed event is returned before waiting for the connection to close" {
        val response = """{"type":"response.completed","response":{"status":"completed","output":[]}}"""
        val reader = object : java.io.BufferedReader(java.io.StringReader("")) {
            private val lines = listOf("data: $response", "").iterator()
            override fun readLine(): String = if (lines.hasNext()) lines.next() else error("must not wait for EOF")
        }
        ReviewClient.readResponse(reader)["status"].toString() shouldBe "\"completed\""
    }
    "complete SSE only exposes message output text" {
        val response = """{"status":"completed","output":[{"type":"reasoning","content":[]},{"type":"message","content":[{"type":"output_text","text":${ReviewContract.json.encodeToString(ReviewContract.json.encodeToString(valid))}}]}]}"""
        ReviewClient.parse("data: {\"type\":\"response.completed\",\"response\":$response}\n\ndata: [DONE]\n\n", date, fragments) shouldBe valid
    }
    "truncated stream rejected" {
        shouldThrowAny { ReviewClient.parse("data: {\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}\n\n", date, fragments) }
    }
    "incomplete response rejected" {
        shouldThrowAny { ReviewClient.parse("{\"status\":\"incomplete\",\"output\":[]}", date, fragments) }
    }
    "endpoint refuses cleartext credentials queries and wrong protocol" {
        listOf("http://example.com/v1/responses", "https://key@example.com/v1/responses", "https://example.com/v1/responses?key=abc", "https://example.com/v1/chat/completions").forEach {
            shouldThrowAny { ReviewClient.validateEndpoint(it) }
        }
    }
    "collector excludes password numeric email and no-learning fields" {
        ReviewCollector.allowed(0x81, 0) shouldBe false
        ReviewCollector.allowed(0xE1, 0) shouldBe false
        ReviewCollector.allowed(2, 0) shouldBe false
        ReviewCollector.allowed(0x21, 0) shouldBe false
        ReviewCollector.allowed(1, 0x1000000) shouldBe false
        ReviewCollector.allowed(1, 0) shouldBe true
        ReviewCollector.allowed(0x20001, 0) shouldBe true
    }
})
