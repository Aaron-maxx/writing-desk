@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.domain.DailyStatDay
import site.yuyu.xiezuotai.domain.DailyStats
import site.yuyu.xiezuotai.domain.heatLevel
import site.yuyu.xiezuotai.domain.last14Days
import site.yuyu.xiezuotai.domain.localDateKey
import site.yuyu.xiezuotai.domain.mergeLocalToday
import site.yuyu.xiezuotai.domain.weekBuckets

/** P1-03：每日目标 + 跨设备统计（热力图、近 14 天柱状图、12 周周曲线）。 */
@Composable
fun StatsScreen(
    vm: AppViewModel,
    messenger: Messenger,
    onBack: () -> Unit,
) {
    val settings by vm.settings.collectAsState()
    val daily by vm.daily.collectAsState()
    val hasCreds by vm.hasCredentials.collectAsState()
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<DailyStats?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }
    val todayKey = localDateKey()
    val localToday = if (daily.date == todayKey) daily.added else 0

    LaunchedEffect(hasCreds, reloadTick) {
        loading = true
        error = null
        if (!hasCreds) {
            stats = null
            error = "尚未设置站点账号密码，仅显示本机今日字数。"
        } else {
            try {
                // 先把本机今日字数上报，再拉取跨设备聚合结果
                vm.pushTodayStats()
                stats = vm.fetchDailyStats(84)
            } catch (e: Exception) {
                stats = null
                error = "统计服务暂不可用：${e.message ?: "未知错误"}（仍显示本机今日数据）"
            }
        }
        loading = false
    }

    fun saveGoal(value: Int) {
        val n = value.coerceIn(1, 100_000)
        scope.launch {
            vm.updateSetting("stats.dailyGoal", n)
            messenger.show("每日目标已保存并同步。")
        }
    }

    StatsContent(
        stats = stats,
        localToday = localToday,
        goal = settings.dailyGoal,
        loading = loading,
        error = error,
        snackbarHostState = messenger.hostState,
        onSetGoal = { saveGoal(it) },
        onRetry = { reloadTick++ },
        onBack = { vm.flushEditorAsync(); onBack() },
    )
}

/** 纯展示的统计页（截图测试直接渲染）。 */
@Composable
fun StatsContent(
    stats: DailyStats?,
    localToday: Int,
    goal: Int,
    loading: Boolean,
    error: String?,
    snackbarHostState: SnackbarHostState,
    onSetGoal: (Int) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val todayKey = localDateKey()
    val days = stats?.let { mergeLocalToday(it.days, todayKey, localToday) } ?: emptyList()
    val target = if (goal > 0) goal else 2000
    val todayWords = maxOf(stats?.today ?: 0, localToday)
    val pct = ((todayWords * 100.0 / target).toInt()).coerceIn(0, 100)
    val weekTotal = if (days.isNotEmpty()) days.takeLast(7).sumOf { it.words } else todayWords
    var goalDraft by remember(goal) { mutableStateOf(goal.toString()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("写作统计", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRetry) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新统计")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            "$todayWords / $target 字",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "今日已写 · 完成 $pct% · 本周 $weekTotal 字",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(8.dp))
                        LinearProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                        )
                        Spacer(Modifier.size(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = goalDraft,
                                onValueChange = { goalDraft = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("每日目标（字）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = {
                                val n = goalDraft.toIntOrNull()?.coerceIn(1, 100_000)
                                if (n != null) onSetGoal(n)
                            }) { Text("保存目标") }
                        }
                        if (loading) {
                            Spacer(Modifier.size(8.dp))
                            Text("加载统计中…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (error != null) {
                            Spacer(Modifier.size(8.dp))
                            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item(key = "heatmap") {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("最近 12 周（热力图）", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.size(4.dp))
                        Text(
                            "每格一天，按当日字数占每日目标的比例着色；跨设备由服务端按设备汇总。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(12.dp))
                        if (days.isEmpty()) {
                            Text(
                                if (loading) "加载中…" else "暂无服务端统计数据。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val base = MaterialTheme.colorScheme.primary
                            val empty = MaterialTheme.colorScheme.surfaceContainerHighest
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                days.chunked(7).forEach { week ->
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        week.forEach { d ->
                                            val level = heatLevel(d.words, target)
                                            val color = if (level == 0) empty else base.copy(alpha = 0.18f + 0.2f * level)
                                            Box(
                                                Modifier
                                                    .size(18.dp)
                                                    .background(color, RoundedCornerShape(3.dp)),
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.size(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("少", style = MaterialTheme.typography.labelSmall)
                                for (level in 0..4) {
                                    Box(
                                        Modifier
                                            .size(12.dp)
                                            .background(
                                                if (level == 0) empty else base.copy(alpha = 0.18f + 0.2f * level),
                                                RoundedCornerShape(2.dp),
                                            ),
                                    )
                                }
                                Text("多（按每日目标）", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            item(key = "bars") {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("最近 14 天（日柱状图）", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.size(12.dp))
                        val last14 = last14Days(days)
                        if (last14.isEmpty()) {
                            Text("暂无数据。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            val maxWords = maxOf(target, last14.maxOfOrNull { it.words } ?: 0, 1)
                            Row(
                                modifier = Modifier.fillMaxWidth().height(150.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                last14.forEach { d ->
                                    val barH = (116f * d.words / maxWords).coerceAtLeast(2f).dp
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom,
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(barH)
                                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                                        )
                                        Spacer(Modifier.size(3.dp))
                                        Text(
                                            d.date.takeLast(2),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "weeks") {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("最近 12 周（周曲线）", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.size(12.dp))
                        val weeks = weekBuckets(days)
                        if (weeks.isEmpty()) {
                            Text("暂无数据。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            val wMax = maxOf(1, weeks.maxOfOrNull { it.words } ?: 1)
                            val lineColor = MaterialTheme.colorScheme.primary
                            Box(Modifier.fillMaxWidth().height(120.dp)) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val topPad = 6.dp.toPx()
                                    val bottomPad = 4.dp.toPx()
                                    val usable = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                                    val pts = weeks.mapIndexed { i, b ->
                                        val x = if (weeks.size <= 1) size.width / 2f else (i.toFloat() / (weeks.size - 1)) * size.width
                                        val y = size.height - bottomPad - (b.words.toFloat() / wMax) * usable
                                        Offset(x, y)
                                    }
                                    for (i in 1 until pts.size) {
                                        drawLine(lineColor, pts[i - 1], pts[i], strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                    }
                                    pts.forEach { drawCircle(lineColor, radius = 3.dp.toPx(), center = it) }
                                }
                            }
                            Row(Modifier.fillMaxWidth()) {
                                weeks.forEachIndexed { i, b ->
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                        if (i % 2 == 0 || i == weeks.lastIndex) {
                                            Text(
                                                b.label,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.size(4.dp))
                            Text(
                                "每周合计最高 ${weeks.maxOfOrNull { it.words } ?: 0} 字 · 共 ${weeks.size} 周",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item(key = "note") {
                Text(
                    "统计由服务端 writing_stats 表按设备每日累计并跨设备聚合；今日字数会合并本机尚未同步的输入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}
