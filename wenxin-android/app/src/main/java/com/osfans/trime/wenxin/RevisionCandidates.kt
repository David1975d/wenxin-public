package com.osfans.trime.wenxin

private val task = Regex("任务|胜任|承担|负责")
private val difficulty = Regex("难|胜任|经验不足|稚拙|协助|帮忙")
private val support = Regex("体谅|理解|不易|不容易|辛苦|分担|支撑|尽一分力")
private val concreteSupport = Regex("分担|尽一分力|承担.{0,4}责任")
private val noise = Regex("[\\p{P}\\p{Z}\\s]+")

internal fun revisionReflectionKey(draft: RevisionDraft): String {
    val source = ReviewContract.json.encodeToString(RevisionDraft.serializer(), draft)
    return java.security.MessageDigest.getInstance("SHA-256")
        .digest(source.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

internal fun revisionCandidates(fragments: List<InputFragment>): List<RevisionDraft> {
    val ordered = fragments.distinctBy { it.id }.sortedBy { it.time }
    val groups = mutableListOf<MutableList<InputFragment>>()
    for (fragment in ordered) {
        val normalized = noise.replace(fragment.text, "")
        if (normalized.length < 8) continue
        val group = groups.lastOrNull { previous ->
            fragment.time - previous.first().time <= 5 * 60_000L &&
                previous.any { relatedRevision(it.text, fragment.text) }
        }
        if (group == null) groups.add(mutableListOf(fragment))
        else if (group.none { noise.replace(it.text, "") == normalized }) group.add(fragment)
    }
    return groups.filter { it.size >= 2 }.map { group ->
        RevisionDraft(group.first().time, group.map { it.text }, group.map { it.time })
    }
}

private fun relatedRevision(first: String, second: String): Boolean {
    val before = noise.replace(first, "")
    val after = noise.replace(second, "")
    if (before == after || before.contains(after) || after.contains(before)) return false
    val shorter = minOf(before.length, after.length)
    val prefix = before.commonPrefixWith(after).length
    val suffix = before.commonSuffixWith(after).length.coerceAtMost(shorter - prefix)
    if (maxOf(before.length, after.length) - prefix - suffix <= 1) return false
    if (support.containsMatchIn(before) && support.containsMatchIn(after) &&
        concreteSupport.containsMatchIn(before) && concreteSupport.containsMatchIn(after)) return true
    if (task.containsMatchIn(before) && difficulty.containsMatchIn(before) &&
        difficulty.containsMatchIn(after) && (task.containsMatchIn(after) || "经验不足" in after)) return true
    val firstTerms = before.windowed(2).toSet()
    val secondTerms = after.windowed(2).toSet()
    val common = firstTerms.intersect(secondTerms) - setOf("您好", "我觉", "觉得", "这个", "我想", "还是", "但是")
    return common.size >= 4 && common.size * 2 >= minOf(firstTerms.size, secondTerms.size)
}
