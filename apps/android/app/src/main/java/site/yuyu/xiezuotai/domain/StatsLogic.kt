package site.yuyu.xiezuotai.domain

/** P1-03：统计页纯计算（与 Web 端口径一致）。 */

/** 热力图等级：按当日字数占每日目标比例分 0..4。 */
fun heatLevel(words: Int, goal: Int): Int {
    val g = if (goal > 0) goal else 2000
    val ratio = words.toDouble() / g
    return when {
        ratio <= 0.0 -> 0
        ratio < 0.25 -> 1
        ratio < 0.5 -> 2
        ratio < 1.0 -> 3
        else -> 4
    }
}

data class WeekBucket(val label: String, val words: Int)

/** 每 7 天一桶，按时间正序，标签取该桶最后一天的 MM-DD。 */
fun weekBuckets(days: List<DailyStatDay>): List<WeekBucket> {
    val out = ArrayList<WeekBucket>()
    var i = days.size
    while (i > 0) {
        val from = maxOf(0, i - 7)
        val chunk = days.subList(from, i)
        val last = chunk.lastOrNull()?.date ?: ""
        val label = if (last.length >= 10) last.substring(5) else last
        out.add(WeekBucket(label, chunk.sumOf { it.words }))
        i -= 7
    }
    return out.reversed()
}

fun last14Days(days: List<DailyStatDay>): List<DailyStatDay> =
    if (days.size <= 14) days else days.subList(days.size - 14, days.size)

/** 把本机今日尚未同步的字数与服务端今日数据合并（取较大值，避免低估）。 */
fun mergeLocalToday(days: List<DailyStatDay>, todayKey: String, localToday: Int): List<DailyStatDay> =
    days.map { d ->
        if (d.date == todayKey && localToday > d.words) d.copy(words = localToday) else d
    }
