package site.yuyu.xiezuotai.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, override val message: String) : Exception(message)

data class DownloadResult(val bytes: ByteArray, val filename: String, val sha256: String?)

class ApiClient(
    private val baseUrlProvider: suspend () -> String,
    private val authProvider: suspend () -> Pair<String, String>?,
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    private suspend fun baseUrl(): String {
        val raw = baseUrlProvider().trim()
        return if (raw.endsWith("/")) raw else "$raw/"
    }

    private suspend fun authHeader(): String {
        val pair = authProvider() ?: throw ApiException(401, "尚未设置站点账号密码，请到设置里填写")
        return Credentials.basic(pair.first, pair.second, Charsets.UTF_8)
    }

    private suspend fun buildUrl(path: String): String = baseUrl() + "api/" + path.trimStart('/')

    private fun errorFrom(status: Int, bytes: ByteArray): ApiException {
        var msg = "请求失败（HTTP $status）"
        try {
            val obj = JSONObject(String(bytes, Charsets.UTF_8))
            val e = obj.optJSONObject("error")
            val m = e?.optString("message", "") ?: ""
            if (m.isNotEmpty()) msg = m
        } catch (_: Exception) {
        }
        if (status == 401) msg = "需要站点账号密码（basic auth），请到设置里填写"
        return ApiException(status, msg)
    }

    private suspend fun callJson(method: String, path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(buildUrl(path))
            .header("Authorization", authHeader())
            .header("Accept", "application/json")
        if (method == "POST") {
            builder.post((body ?: JSONObject()).toString().toRequestBody(jsonMedia))
        } else if (method == "DELETE") {
            builder.delete()
        } else if (method == "PUT") {
            builder.put((body ?: JSONObject()).toString().toRequestBody(jsonMedia))
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) throw errorFrom(resp.code, bytes)
            JSONObject(String(bytes, Charsets.UTF_8))
        }
    }

    private suspend fun callBytes(path: String, body: JSONObject?): DownloadResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(buildUrl(path))
            .header("Authorization", authHeader())
        if (body != null) builder.post(body.toString().toRequestBody(jsonMedia)) else builder.get()
        client.newCall(builder.build()).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) throw errorFrom(resp.code, bytes)
            val cd = resp.header("Content-Disposition") ?: ""
            DownloadResult(bytes, parseFilename(cd), resp.header("X-Content-SHA256"))
        }
    }

    private fun parseFilename(cd: String): String {
        val star = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(cd)
        if (star != null) {
            try {
                return URLDecoder.decode(star.groupValues[1], "UTF-8")
            } catch (_: Exception) {
            }
        }
        val plain = Regex("filename=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(cd)
        return plain?.groupValues?.get(1) ?: "download.bin"
    }

    suspend fun pull(since: Long, limit: Int, deviceId: String, deviceName: String): JSONObject {
        val q = "sync/pull?since=$since&limit=$limit&deviceId=${enc(deviceId)}&deviceName=${enc(deviceName)}"
        return callJson("GET", q)
    }

    suspend fun push(deviceId: String, deviceName: String, mutations: org.json.JSONArray): JSONObject {
        val body = JSONObject()
            .put("deviceId", deviceId)
            .put("deviceName", deviceName)
            .put("platform", "android")
            .put("mutations", mutations)
        return callJson("POST", "sync/push", body)
    }

    suspend fun resolveConflict(id: String, resolution: String, deviceId: String, deviceName: String): JSONObject {
        val body = JSONObject()
            .put("resolution", resolution)
            .put("deviceId", deviceId)
            .put("deviceName", deviceName)
        return callJson("POST", "conflicts/${enc(id)}/resolve", body)
    }

    suspend fun exportBook(bookId: String, format: String, options: JSONObject): DownloadResult {
        val body = JSONObject().put("bookId", bookId).put("format", format).put("options", options)
        return callBytes("export", body)
    }

    suspend fun exportBackup(): DownloadResult = callBytes("backup/export", null)

    suspend fun importBackup(bytes: ByteArray, filename: String): JSONObject = withContext(Dispatchers.IO) {
        val safeName = filename.replace(Regex("[^A-Za-z0-9._\\-]"), "_").ifEmpty { "backup.zip" }
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", safeName, bytes.toRequestBody("application/zip".toMediaType()))
            .build()
        val req = Request.Builder()
            .url(buildUrl("backup/import"))
            .header("Authorization", authHeader())
            .post(multipart)
            .build()
        client.newCall(req).execute().use { resp ->
            val out = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) throw errorFrom(resp.code, out)
            JSONObject(String(out, Charsets.UTF_8))
        }
    }

    // ───────────── P1：搜索/替换、TXT 拆章、统计、异地备份 ─────────────

    suspend fun searchBook(bookId: String, query: String, caseSensitive: Boolean): JSONObject =
        callJson("GET", "search?bookId=${enc(bookId)}&q=${enc(query)}&caseSensitive=${if (caseSensitive) "1" else "0"}")

    suspend fun replaceInBook(
        bookId: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
        deviceId: String,
    ): JSONObject {
        val body = JSONObject()
            .put("bookId", bookId)
            .put("query", query)
            .put("replacement", replacement)
            .put("caseSensitive", caseSensitive)
            .put("deviceId", deviceId)
        return callJson("POST", "replace", body)
    }

    suspend fun previewTxtImport(text: String, title: String): JSONObject {
        val body = JSONObject().put("text", text).put("title", title)
        return callJson("POST", "import/txt/preview", body)
    }

    suspend fun importTxtBook(payload: JSONObject): JSONObject = callJson("POST", "import/txt", payload)

    suspend fun pushDailyStat(deviceId: String, deviceName: String, date: String, words: Int): JSONObject {
        val body = JSONObject()
            .put("deviceId", deviceId)
            .put("deviceName", deviceName)
            .put("date", date)
            .put("words", words)
        return callJson("POST", "stats/daily", body)
    }

    suspend fun fetchDailyStats(days: Int): JSONObject = callJson("GET", "stats/daily?days=$days")

    suspend fun remoteBackupStatus(): JSONObject = callJson("GET", "backup/remote/status")

    suspend fun remoteBackupUpload(): JSONObject = callJson("POST", "backup/remote/upload", JSONObject())

    suspend fun remoteBackupDrill(): JSONObject = callJson("POST", "backup/remote/drill", JSONObject())

    // ───────────── P2：图文、AI 辅助 ─────────────

    suspend fun fetchRichDoc(chapterId: String): JSONObject = callJson("GET", "rich/${enc(chapterId)}")

    suspend fun aiStatus(): JSONObject = callJson("GET", "ai/status")

    suspend fun saveAiConfig(endpoint: String, model: String, apiKey: String): JSONObject {
        val body = JSONObject().put("endpoint", endpoint).put("model", model)
        if (apiKey.isNotBlank()) body.put("apiKey", apiKey)
        return callJson("POST", "ai/config", body)
    }

    suspend fun clearAiConfig(): JSONObject = callJson("DELETE", "ai/config")

    suspend fun aiAssist(action: String, text: String, instruction: String, context: String): JSONObject {
        val body = JSONObject()
            .put("action", action)
            .put("text", text)
            .put("instruction", instruction)
            .put("context", context)
        return callJson("POST", "ai/assist", body)
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
}
