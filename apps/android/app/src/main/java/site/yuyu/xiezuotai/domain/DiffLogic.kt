package site.yuyu.xiezuotai.domain

/** P1-10：与 Web 端 shared.ts 相同语义的行级/逐字 diff 与 hunk 局部合并。 */

data class DiffLine(val type: String, val text: String)
data class DiffChar(val type: String, val text: String)
data class DiffHunk(val id: Int, val type: String, val ops: List<DiffLine>)

/** 行级 LCS diff；两侧很大时降级为整段删除+新增（保留前后缀相同行）。 */
fun diffLines(oldText: String, newText: String): List<DiffLine> {
    val a = normalizeNewlines(oldText).split("\n")
    val b = normalizeNewlines(newText).split("\n")
    var prefix = 0
    while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) prefix++
    var suffix = 0
    while (suffix < a.size - prefix && suffix < b.size - prefix && a[a.size - 1 - suffix] == b[b.size - 1 - suffix]) suffix++
    val am = a.subList(prefix, a.size - suffix)
    val bm = b.subList(prefix, b.size - suffix)
    val result = ArrayList<DiffLine>()
    for (i in 0 until prefix) result.add(DiffLine("same", a[i]))
    if (am.size.toLong() * bm.size.toLong() <= 600_000L) {
        val n = am.size
        val m = bm.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (am[i] == bm[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            if (am[i] == bm[j]) {
                result.add(DiffLine("same", am[i])); i++; j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                result.add(DiffLine("del", am[i++])); 
            } else {
                result.add(DiffLine("add", bm[j++]))
            }
        }
        while (i < n) result.add(DiffLine("del", am[i++]))
        while (j < m) result.add(DiffLine("add", bm[j++]))
    } else {
        for (t in am) result.add(DiffLine("del", t))
        for (t in bm) result.add(DiffLine("add", t))
    }
    for (i in 0 until suffix) result.add(DiffLine("same", a[a.size - suffix + i]))
    return result
}

private fun codePoints(text: String): List<String> {
    val out = ArrayList<String>()
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        out.add(String(Character.toChars(cp)))
        i += Character.charCount(cp)
    }
    return out
}

/** 逐字 LCS diff；群体过大（>25 万格）时退化为整段替换。 */
fun diffChars(oldText: String, newText: String): List<DiffChar> {
    val a = codePoints(normalizeNewlines(oldText))
    val b = codePoints(normalizeNewlines(newText))
    if (a.size.toLong() * b.size.toLong() > 250_000L) {
        val out = ArrayList<DiffChar>()
        if (a.isNotEmpty()) out.add(DiffChar("del", a.joinToString("")))
        if (b.isNotEmpty()) out.add(DiffChar("add", b.joinToString("")))
        return out
    }
    val n = a.size
    val m = b.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val raw = ArrayList<DiffChar>()
    var i = 0
    var j = 0
    while (i < n && j < m) {
        if (a[i] == b[j]) {
            raw.add(DiffChar("same", a[i])); i++; j++
        } else if (dp[i + 1][j] >= dp[i][j + 1]) {
            raw.add(DiffChar("del", a[i++]))
        } else {
            raw.add(DiffChar("add", b[j++]))
        }
    }
    while (i < n) raw.add(DiffChar("del", a[i++]))
    while (j < m) raw.add(DiffChar("add", b[j++]))
    val merged = ArrayList<DiffChar>()
    for (x in raw) {
        val last = merged.lastOrNull()
        if (last != null && last.type == x.type) {
            merged[merged.lastIndex] = DiffChar(last.type, last.text + x.text)
        } else {
            merged.add(x)
        }
    }
    return merged
}

/** 把行级 diff 按连续变更分组为可勾选的 hunk。 */
fun buildLineHunks(oldText: String, newText: String): List<DiffHunk> {
    val diff = diffLines(oldText, newText)
    val hunks = ArrayList<DiffHunk>()
    var id = 0
    var curType: String? = null
    var curOps = ArrayList<DiffLine>()
    fun flush() {
        val type = curType ?: return
        hunks.add(DiffHunk(id++, type, curOps))
        curOps = ArrayList()
    }
    for (d in diff) {
        val typ = if (d.type == "same") "same" else "change"
        if (typ != curType) {
            flush()
            curType = typ
        }
        curOps.add(d)
    }
    flush()
    return hunks
}

/** 从 oldText 出发，accepted 中的变更 hunk 采用 newText 的行，其余保留旧行。 */
fun applySelectedHunks(oldText: String, hunks: List<DiffHunk>, accepted: Set<Int>): String {
    val out = ArrayList<String>()
    for (h in hunks) {
        if (h.type == "same") {
            for (op in h.ops) out.add(op.text)
        } else if (h.id in accepted) {
            for (op in h.ops) if (op.type == "add") out.add(op.text)
        } else {
            for (op in h.ops) if (op.type == "del") out.add(op.text)
        }
    }
    return out.joinToString("\n")
}
