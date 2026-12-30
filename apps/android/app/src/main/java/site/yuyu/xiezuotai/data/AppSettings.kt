package site.yuyu.xiezuotai.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import site.yuyu.xiezuotai.domain.ExportOptions
import site.yuyu.xiezuotai.domain.ShortcutKeymap

val DEFAULT_PUNCTUATION = listOf("，", "。", "！", "？", "；", "：", "“", "”", "‘", "’", "（", "）", "——", "……", "《", "》")

data class AppSettings(
    val theme: String = "day",
    // Android 12+ 跟随系统壁纸取色（Material You）；关闭或旧系统时用应用内 fallback palette
    val dynamicColor: Boolean = true,
    val fontFamily: String = "sans",
    val fontSize: Int = 18,
    val lineHeight: Float = 1.8f,
    val paragraphSpacing: Float = 0.4f,
    val firstLineIndent: Boolean = true,
    val pageWidth: String = "normal",
    val punctuation: List<String> = DEFAULT_PUNCTUATION,
    val names: List<String> = emptyList(),
    val shortcutVisible: Boolean = true,
    // P1-04：桌面/外接键盘快捷键（与 Web 同步）
    val keymap: ShortcutKeymap = ShortcutKeymap(),
    // P1-03：每日目标（与 Web 同步）
    val dailyGoal: Int = 2000,
    // P1-06：导出模板 default / qimao（与 Web 的 export.template 同步）
    val exportTemplate: String = "default",
    val exportOptions: ExportOptions = ExportOptions(),
)

fun defaultSettingJson(key: String): String = when (key) {
    "editor.theme" -> JSONObject.quote("day")
    "theme.dynamicColor" -> "true"
    "editor.fontFamily" -> JSONObject.quote("sans")
    "editor.fontSize" -> "18"
    "editor.lineHeight" -> "1.8"
    "editor.paragraphSpacing" -> "0.4"
    "editor.firstLineIndent" -> "true"
    "editor.pageWidth" -> JSONObject.quote("normal")
    "shortcut.punctuation" -> JSONArray(DEFAULT_PUNCTUATION).toString()
    "shortcut.names" -> "[]"
    "shortcut.visible" -> "true"
    "shortcut.keymap" -> keymapToJson(DEFAULT_KEYMAP).toString()
    "stats.dailyGoal" -> "2000"
    "export.template" -> JSONObject.quote("default")
    "export.options" -> JSONObject()
        .put("includeOutline", true)
        .put("includeBookHeader", true)
        .put("includeVolumeTitles", true)
        .put("includeChapterTitles", true)
        .toString()
    else -> "null"
}

val DEFAULT_SETTING_KEYS = listOf(
    "editor.theme", "theme.dynamicColor", "editor.fontFamily", "editor.fontSize", "editor.lineHeight",
    "editor.paragraphSpacing", "editor.firstLineIndent", "editor.pageWidth",
    "shortcut.punctuation", "shortcut.names", "shortcut.visible", "shortcut.keymap",
    "stats.dailyGoal", "export.template", "export.options",
)

private fun jsonValue(valueJson: String): Any? = try {
    JSONTokener(valueJson).nextValue()
} catch (_: Exception) {
    null
}

private fun readStringList(value: Any?, fallback: List<String>): List<String> {
    if (value !is JSONArray) return fallback
    val out = ArrayList<String>()
    for (i in 0 until value.length()) {
        val s = value.optString(i, "")
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}

fun parseSettings(rows: List<SettingEntity>): AppSettings {
    var s = AppSettings()
    for (row in rows) {
        val value = jsonValue(row.valueJson)
        s = when (row.key) {
            "editor.theme" -> s.copy(theme = value as? String ?: s.theme)
            "theme.dynamicColor" -> s.copy(dynamicColor = value as? Boolean ?: s.dynamicColor)
            "editor.fontFamily" -> s.copy(fontFamily = value as? String ?: s.fontFamily)
            "editor.fontSize" -> s.copy(fontSize = ((value as? Number)?.toInt() ?: s.fontSize).coerceIn(16, 28))
            "editor.lineHeight" -> s.copy(lineHeight = ((value as? Number)?.toFloat() ?: s.lineHeight).coerceIn(1.4f, 2.2f))
            "editor.paragraphSpacing" -> s.copy(paragraphSpacing = ((value as? Number)?.toFloat() ?: s.paragraphSpacing).coerceIn(0f, 1f))
            "editor.firstLineIndent" -> s.copy(firstLineIndent = value as? Boolean ?: s.firstLineIndent)
            "editor.pageWidth" -> s.copy(pageWidth = value as? String ?: s.pageWidth)
            "shortcut.punctuation" -> s.copy(punctuation = readStringList(value, s.punctuation))
            "shortcut.names" -> s.copy(names = readStringList(value, s.names))
            "shortcut.visible" -> s.copy(shortcutVisible = value as? Boolean ?: s.shortcutVisible)
            "shortcut.keymap" -> s.copy(keymap = parseKeymap(value as? JSONObject))
            "stats.dailyGoal" -> s.copy(dailyGoal = ((value as? Number)?.toInt() ?: s.dailyGoal).coerceIn(1, 100_000))
            "export.template" -> s.copy(exportTemplate = if (value == "qimao") "qimao" else "default")
            "export.options" -> {
                val obj = value as? JSONObject
                if (obj != null) {
                    s.copy(
                        exportOptions = ExportOptions(
                            includeOutline = obj.optBoolean("includeOutline", true),
                            includeBookHeader = obj.optBoolean("includeBookHeader", true),
                            includeVolumeTitles = obj.optBoolean("includeVolumeTitles", true),
                            includeChapterTitles = obj.optBoolean("includeChapterTitles", true),
                        ),
                    )
                } else s
            }
            else -> s
        }
    }
    return s
}

fun exportOptionsJson(o: ExportOptions): String = JSONObject()
    .put("includeOutline", o.includeOutline)
    .put("includeBookHeader", o.includeBookHeader)
    .put("includeVolumeTitles", o.includeVolumeTitles)
    .put("includeChapterTitles", o.includeChapterTitles)
    .toString()
