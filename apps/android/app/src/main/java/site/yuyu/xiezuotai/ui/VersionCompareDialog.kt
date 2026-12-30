@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import site.yuyu.xiezuotai.data.SnapshotEntity
import site.yuyu.xiezuotai.domain.applySelectedHunks
import site.yuyu.xiezuotai.domain.buildLineHunks
import site.yuyu.xiezuotai.domain.diffChars
import site.yuyu.xiezuotai.domain.formatDateTime
import site.yuyu.xiezuotai.domain.snapshotReasonLabel

/** P1-10：版本对比（任选两版本）与按 hunk 勾选的局部合并。 */
@Composable
fun VersionCompareDialog(
    baseline: SnapshotEntity,
    snapshots: List<SnapshotEntity>,
    currentContent: String,
    onDismiss: () -> Unit,
    onMerge: (String) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            VersionCompareContent(
                baseline = baseline,
                snapshots = snapshots,
                currentContent = currentContent,
                onDismiss = onDismiss,
                onMerge = onMerge,
            )
        }
    }
}

/** 纯展示的版本对比内容（截图测试直接渲染）。 */
@Composable
fun VersionCompareContent(
    baseline: SnapshotEntity,
    snapshots: List<SnapshotEntity>,
    currentContent: String,
    onDismiss: () -> Unit,
    onMerge: (String) -> Unit,
) {
    var targetId by remember(baseline.id) { mutableStateOf("current") }
    var mode by remember(baseline.id) { mutableStateOf("line") }
    var accepted by remember(baseline.id, targetId) { mutableStateOf(setOf<Int>()) }
    var confirmMerge by remember { mutableStateOf(false) }

    val others = snapshots.filter { it.id != baseline.id }
    val targetSnapshot = if (targetId == "current") null else others.firstOrNull { it.id == targetId }
    val targetText = if (targetId == "current") currentContent else targetSnapshot?.content ?: ""
    val hunks = remember(baseline.content, targetText) { buildLineHunks(baseline.content, targetText) }
    val changeHunks = remember(hunks) { hunks.filter { it.type == "change" } }

    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("版本对比与局部合并", style = MaterialTheme.typography.titleLarge)
                Text(
                    "基线：${snapshotReasonLabel(baseline.reason)} · ${formatDateTime(baseline.createdAt)} · ${baseline.wordCount} 字",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "关闭版本对比")
            }
        }
        Spacer(Modifier.size(10.dp))
        Text("对比目标（任选当前正文或另一条快照）", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.size(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "current") {
                FilterChip(
                    selected = targetId == "current",
                    onClick = { targetId = "current" },
                    label = { Text("当前正文") },
                )
            }
            items(others, key = { it.id }) { s ->
                FilterChip(
                    selected = targetId == s.id,
                    onClick = { targetId = s.id },
                    label = { Text("${snapshotReasonLabel(s.reason)} ${formatDateTime(s.createdAt)}") },
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == "line",
                onClick = { mode = "line" },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                label = { Text("逐行 + 局部合并") },
            )
            SegmentedButton(
                selected = mode == "char",
                onClick = { mode = "char" },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                label = { Text("逐字对比") },
            )
        }
        Spacer(Modifier.size(8.dp))

        if (mode == "char") {
            val chars = remember(baseline.content, targetText) { diffChars(baseline.content, targetText) }
            val addColor = MaterialTheme.colorScheme.primaryContainer
            val delColor = MaterialTheme.colorScheme.errorContainer
            val annotated: AnnotatedString = remember(chars, addColor, delColor) {
                buildAnnotatedString {
                    chars.take(400).forEach { c ->
                        val style = when (c.type) {
                            "add" -> SpanStyle(background = addColor)
                            "del" -> SpanStyle(background = delColor)
                            else -> SpanStyle()
                        }
                        withStyle(style) { append(c.text) }
                    }
                }
            }
            val totalChars = remember(chars) { chars.sumOf { it.text.length } }
            val shownChars = remember(chars) { chars.take(400).sumOf { it.text.length } }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)).padding(10.dp),
            ) {
                Text(annotated, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.SansSerif))
                if (totalChars > shownChars) {
                    Spacer(Modifier.size(6.dp))
                    Text(
                        "内容较长，仅展示前 400 个 diff 块；可切换到「逐行」查看全文并局部合并。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "勾选要采纳的变更（未勾选保留基线行）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { accepted = changeHunks.map { it.id }.toSet() },
                    enabled = changeHunks.isNotEmpty(),
                ) { Text("全选") }
                TextButton(
                    onClick = { accepted = emptySet() },
                    enabled = accepted.isNotEmpty(),
                ) { Text("全不选") }
            }
            Spacer(Modifier.size(4.dp))
            if (hunks.isEmpty()) {
                Text("两个版本内容一致。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(hunks, key = { it.id }) { h ->
                        if (h.type == "same") {
                            Text(
                                h.ops.joinToString("\n") { it.text.ifEmpty { " " } },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        } else {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (h.id in accepted) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                                        else Color.Transparent,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .padding(vertical = 2.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = h.id in accepted,
                                        onCheckedChange = { checked ->
                                            accepted = if (checked) accepted + h.id else accepted - h.id
                                        },
                                    )
                                    Text("采纳变更 #${h.id + 1}", style = MaterialTheme.typography.labelMedium)
                                }
                                h.ops.forEach { op ->
                                    val prefix = when (op.type) {
                                        "add" -> "+ "
                                        "del" -> "- "
                                        else -> "  "
                                    }
                                    val color = when (op.type) {
                                        "add" -> MaterialTheme.colorScheme.primary
                                        "del" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                    Text(
                                        prefix + op.text.ifEmpty { " " },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = color,
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(6.dp))
            Text(
                "两版本差异 ${changeHunks.size} 处；恢复/合并只替换正文，不改标题。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.size(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "合并前会自动保存当前正文快照",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("关闭") }
            Spacer(Modifier.size(6.dp))
            Button(
                onClick = { confirmMerge = true },
                enabled = mode == "line" && changeHunks.isNotEmpty(),
            ) { Text("局部合并到当前章节") }
        }
    }

    if (confirmMerge) {
        AlertDialog(
            onDismissRequest = { confirmMerge = false },
            title = { Text("确认局部合并") },
            text = {
                Text("将以所选基线快照为准，把勾选的 ${accepted.size} 处变更合并到当前章节；合并前当前正文会自动保存为「恢复前快照」。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMerge = false
                    onMerge(applySelectedHunks(baseline.content, hunks, accepted))
                }) { Text("合并") }
            },
            dismissButton = { TextButton(onClick = { confirmMerge = false }) { Text("取消") } },
        )
    }
}
