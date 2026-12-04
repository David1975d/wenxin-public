package com.osfans.trime.wenxin

import java.text.BreakIterator
import java.util.Locale

data class ExpressionWord(val word: String, val sources: List<InputFragment>, val days: Int)
data class LongExpression(val parts: List<InputFragment>, val length: Int, val reading: String)
data class ExpressionInsights(val longest: LongExpression?, val words: List<ExpressionWord>)

private val continuation = Regex("^(尤其是|具体来说|换句话说|我的意思是|之所以|举个例子|比如说|更准确地说|这也是|其中最|特别是)")
private val topicChange = Regex("^(换个话题|对了|另外一件事|说到别的|先不说这个|顺便问)")
private val clearTypos = mapOf("不知所错" to "不知所措", "迫不急待" to "迫不及待", "再接再励" to "再接再厉")

private fun longestExpression(entries: List<InputFragment>, terms: Map<String, Set<String>>): LongExpression? {
    val characters = BreakIterator.getCharacterInstance(Locale.CHINESE)
    val parts = mutableListOf<InputFragment>()
    var length = 0
    var bestLength = 0
    var best = emptyList<InputFragment>()
    fun finish() {
        if (length > 0 && length >= bestLength) { best = parts.toList(); bestLength = length }
        parts.clear(); length = 0
    }
    for (entry in entries.sortedBy { it.time }) {
        val previous = parts.lastOrNull()
        val body = entry.text.trim()
        if (body.isEmpty()) continue
        if (previous != null) {
            val gap = entry.time - previous.time
            val shared = terms[entry.id].orEmpty().intersect(terms[previous.id].orEmpty()).size
            val continues = continuation.containsMatchIn(body)
            val related = when {
                topicChange.containsMatchIn(body) -> false
                shared >= 2 || (continues && shared > 0) -> gap <= 10 * 60_000L
                shared > 0 || continues -> gap <= 3 * 60_000L
                else -> false
            }
            if (!related || ReviewContract.day(previous.time) != ReviewContract.day(entry.time) || entry.time - parts.first().time > 20 * 60_000L) finish()
        }
        parts.add(entry)
        characters.setText(body)
        var start = characters.first()
        var end = characters.next()
        while (end != BreakIterator.DONE) {
            if (body.substring(start, end).isNotBlank()) length++
            start = end; end = characters.next()
        }
    }
    finish()
    if (best.isEmpty()) return null
    val lines = mutableListOf<String>()
    for (entry in best) {
        val clean = clearTypos.entries.fold(entry.text) { value, typo -> value.replace(typo.key, typo.value) }
        if (clean.trim().length < 6 || lines.lastOrNull()?.trim() != clean.trim()) lines.add(clean)
    }
    return LongExpression(best, bestLength, lines.joinToString("\n"))
}

private val links = Regex("""(?i)(?:https?://|www\.)[^\s，。！？]+""")
private val stopWords = "这个 那个 我们 你们 他们 一个 一些 今天 昨天 明天 现在 时候 因为 所以 但是 然后 就是 还是 可以 可能 觉得 已经 什么 怎么 这样 那样 真的 比较 如果 还有 好的 收到 哈哈 谢谢 the and this that with for you".split(' ').toSet()
private val conversational = "一下 一点 有点 不是 也是 都是 其实 感觉 真的 只有 没有 不会 不能 应该 不过 而且 或者 以及 所有 这个时候 那么 这么 我在 你在 他在 她在 它在 我是 你是 我就 你就 我也 你也 来说 的话 之类".split(' ').toSet()
private val clauseBoundary = Regex("[，。！？；、,.!?;\\r\\n]+")
private val childContext = Regex("宝宝.{0,3}(睡|吃|喝|哭|发烧|咳嗽|长牙|上学|体检|生病)|给宝宝")
private val recognitionContexts = listOf(
    Regex("事件|行为|情况|风险|问题|真伪|是否|能否|判断|辨别|检测"),
    Regex("图像|图片|照片|截图|文字|语音|声音|声纹|人脸|指纹|OCR", RegexOption.IGNORE_CASE),
)
private val namedEntities = mapOf("谷歌" to "谷歌|Google", "酱香饼" to "酱香饼")
private val compoundSuffixes = mapOf("香饼" to "酱香饼")
private val contextualWords = setOf("识别")
private val genericExpressions = "不在 刚刚 看到 看见 奇怪 一切 片段".split(' ').toSet()

private fun orderedTokenKey(words: List<String>): List<String> = words.sorted()

private fun containsTitleCharacters(longer: String, shorter: String): Boolean {
    val available = longer.filter(Char::isLetterOrDigit).lowercase(Locale.ROOT).groupingBy { it }.eachCount()
    val required = shorter.filter(Char::isLetterOrDigit).lowercase(Locale.ROOT).groupingBy { it }.eachCount()
    return required.values.sum() >= 4 && required.all { (character, count) ->
        available.getOrDefault(character, 0) >= count
    }
}

internal fun distinctFrequentTopics(ranked: List<ExpressionWord>): List<ExpressionWord> {
    val kept = mutableListOf<ExpressionWord>()
    for (item in ranked) {
        val ids = item.sources.map { it.id }.toSet()
        val duplicate = kept.any { other ->
            val overlap = other.sources.count { it.id in ids }
            val sharedTitle = item.word.windowed(2).any { it in other.word } ||
                containsTitleCharacters(item.word, other.word) || containsTitleCharacters(other.word, item.word)
            overlap >= 2 && sharedTitle && overlap * 2 >= ids.size &&
                (overlap == ids.size || overlap * 2 >= other.sources.size)
        }
        if (!duplicate) kept.add(item)
    }
    return kept
}

private fun titleKey(title: String, tokenizer: BreakIterator): List<String> {
    val normalized = title.lowercase(Locale.ROOT)
    tokenizer.setText(normalized)
    val tokens = mutableListOf<String>()
    var start = tokenizer.first()
    var end = tokenizer.next()
    while (end != BreakIterator.DONE) {
        val token = normalized.substring(start, end)
        if (token.any { it.isLetterOrDigit() }) tokens.add(token)
        start = end
        end = tokenizer.next()
    }
    return orderedTokenKey(tokens)
}

fun expressionInsights(entries: List<InputFragment>): ExpressionInsights {
    val tokenizer = BreakIterator.getWordInstance(Locale.CHINESE)
    val terms = mutableMapOf<String, Set<String>>()
    val frequencyTerms = mutableMapOf<String, Set<String>>()
    val sources = mutableMapOf<String, MutableList<InputFragment>>()
    val seenText = mutableSetOf<Pair<String, List<String>>>()
    val unique = entries.distinctBy { it.id }.sortedByDescending { it.time }
    for (entry in unique) {
        val normalized = links.replace(entry.text.lowercase(Locale.ROOT), " ").trim()
        tokenizer.setText(normalized)
        val seen = mutableSetOf<String>()
        val tokens = mutableListOf<String>()
        var start = tokenizer.first()
        var end = tokenizer.next()
        while (end != BreakIterator.DONE) {
            val word = normalized.substring(start, end)
            if (word.any { it.isLetterOrDigit() }) tokens.add(word)
            if (word.length in 2..32 && word.all { it.isLetter() } && word !in stopWords) seen.add(word)
            start = end
            end = tokenizer.next()
        }
        terms[entry.id] = seen
        val words = seen.filterTo(mutableSetOf()) { word ->
            val fullName = compoundSuffixes[word]
            fullName == null || word in normalized.replace(fullName, "")
        }
        for (word in contextualWords + namedEntities.keys) {
            if (Regex(namedEntities[word] ?: word, RegexOption.IGNORE_CASE).containsMatchIn(normalized)) words.add(word)
        }
        frequencyTerms[entry.id] = words
        if (seenText.add(ReviewContract.day(entry.time) to orderedTokenKey(tokens))) {
            for (word in words) sources.getOrPut(word) { mutableListOf() }.add(entry)
        }
    }
    val frequent = sources.mapNotNull { (word, matches) ->
        if (word in conversational || word in genericExpressions || word == "google" || matches.size < 2) return@mapNotNull null
        val prefix = compoundSuffixes[word]?.removeSuffix(word)
        val pattern = Regex(namedEntities[word] ?: (prefix?.let { "(?<!${Regex.escape(it)})" }.orEmpty() +
            Regex.escape(word)), RegexOption.IGNORE_CASE)
        val byContext = linkedMapOf<String, MutableList<InputFragment>>()
        for (fragment in matches) {
            val normalized = links.replace(fragment.text.lowercase(Locale.ROOT), " ")
            val context = clauseBoundary.split(normalized).asSequence()
                .filter { pattern.containsMatchIn(it) && (word != "宝宝" || childContext.containsMatchIn(it)) }
                .flatMap { clause ->
                    val occurrences = pattern.findAll(clause).toList()
                    val nearbyTerms = frequencyTerms[fragment.id].orEmpty().asSequence().filter { companion ->
                        companion != word && companion !in conversational && companion !in genericExpressions && word !in companion && companion !in word &&
                            occurrences.any { occurrence ->
                                val nearby = clause.substring(
                                    (occurrence.range.first - 16).coerceAtLeast(0),
                                    (occurrence.range.last + 17).coerceAtMost(clause.length),
                                )
                                val fullName = compoundSuffixes[companion]
                                companion in if (fullName == null) nearby else nearby.replace(fullName, "")
                            }
                    }
                    when (word) {
                        in namedEntities -> sequenceOf("entity:$word")
                        "识别" -> {
                            val senses = recognitionContexts.indices.filter { recognitionContexts[it].containsMatchIn(clause) }
                            if (senses.size == 1) sequenceOf("recognition:${senses.single()}") else nearbyTerms
                        }
                        else -> nearbyTerms
                    }
                }.toSet()
            for (companion in context) byContext.getOrPut(companion) { mutableListOf() }.add(fragment)
        }
        val (context, evidence) = byContext.maxByOrNull { it.value.size } ?: return@mapNotNull null
        if (evidence.size < 2) return@mapNotNull null
        val label = when (context) {
            "entity:$word" -> word
            "recognition:0" -> "识别事件或风险"
            "recognition:1" -> "识别图像、文字或声音"
            else -> {
                val phrases = listOf("$word$context", "$context$word", "$word $context", "$context $word")
                phrases.firstOrNull { phrase -> evidence.all { it.text.contains(phrase, ignoreCase = true) } }
                    ?: evidence.asSequence().flatMap { fragment -> clauseBoundary.split(fragment.text).asSequence() }
                        .mapNotNull { clause ->
                            val wordStart = clause.indexOf(word, ignoreCase = true)
                            val contextStart = clause.indexOf(context, ignoreCase = true)
                            if (wordStart < 0 || contextStart < 0) return@mapNotNull null
                            val start = minOf(wordStart, contextStart)
                            val end = maxOf(wordStart + word.length, contextStart + context.length)
                            clause.substring(start, end).trim().takeIf { it.length <= 24 }
                        }
                        .minByOrNull { it.length }
                    ?: return@mapNotNull null
            }
        }
        val identity = if (context.startsWith("entity:") || context.startsWith("recognition:")) {
            listOf(context)
        } else orderedTokenKey(listOf(word, context))
        identity to ExpressionWord(label, evidence, evidence.distinctBy { ReviewContract.day(it.time) }.size)
    }.sortedWith(compareByDescending<Pair<List<String>, ExpressionWord>> { it.second.days }
        .thenByDescending { it.second.sources.size }.thenByDescending { it.second.word.length }.thenBy { it.second.word })
        .distinctBy { it.first }
        .map { it.second }
        .distinctBy { titleKey(it.word, tokenizer) }
        .distinctBy { item -> item.sources.map { it.id }.toSet() }
    val distinctTopics = frequent.filterNot { item ->
        frequent.any { other ->
            other.word != item.word &&
                (item.word in other.word || (other.word in compoundSuffixes.values && other.word in item.word) ||
                    (other.sources.size > item.sources.size && containsTitleCharacters(item.word, other.word))) &&
                item.sources.all { source -> other.sources.any { it.id == source.id } }
        }
    }
    return ExpressionInsights(longestExpression(unique, terms), distinctFrequentTopics(distinctTopics))
}
