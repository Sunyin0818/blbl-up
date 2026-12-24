package blbl.cat3399.core.log

import blbl.cat3399.BuildConfig
import blbl.cat3399.core.net.BiliClient
import blbl.cat3399.core.net.await
import blbl.cat3399.core.net.ipv4OnlyDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 日志上传：CNB Release 资产。
 *
 * 流程（与 scripts/release.sh 的资产上传一致）：
 *   1. GET  /{repo}/-/releases                      找到 tag=[CNB_LOG_RELEASE_TAG] 的 Release
 *   2. POST /{repo}/-/releases/{id}/asset-upload-url  取预签名 upload_url / verify_url
 *   3. PUT  upload_url                                传 zip
 *   4. POST verify_url                                确认落盘
 *
 * 仓库、Release 标签、令牌来自构建配置（CNB_LOG_REPO / CNB_LOG_RELEASE_TAG / CNB_LOG_TOKEN），
 * 未配置令牌时上传直接失败，不会把日志发去其它服务器。
 */
object LogUploadClient {
    private const val TAG = "LogUploadClient"

    private const val CNB_API = "https://api.cnb.cool"

    // Keep aligned with Worker-side limits.
    private const val MAX_UPLOAD_BYTES: Long = 20L * 1024 * 1024

    private val repo: String
        get() = BuildConfig.CNB_LOG_REPO

    private val token: String
        get() = BuildConfig.CNB_LOG_TOKEN

    private val releaseTag: String
        get() = BuildConfig.CNB_LOG_RELEASE_TAG

    @Volatile
    private var releaseIdCache: String? = null

    data class UploadResult(
        val key: String,
        val id: String?,
        val sizeBytes: Long?,
    )

    private data class UploadTarget(
        val uploadUrl: String,
        val verifyUrl: String,
    )

    private val okHttpLazy: Lazy<OkHttpClient> =
        lazy {
            OkHttpClient.Builder()
                .dns(ipv4OnlyDns { BiliClient.prefs.ipv4OnlyEnabled })
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.MINUTES)
                .build()
        }

    private val okHttp: OkHttpClient
        get() = okHttpLazy.value

    suspend fun uploadZip(
        file: File,
        fileName: String = file.name,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): UploadResult {
        val f = file.takeIf { it.exists() && it.isFile } ?: throw IOException("日志文件不存在")
        val len = runCatching { f.length() }.getOrDefault(0L).coerceAtLeast(0L)
        if (len <= 0L) throw IOException("日志文件为空")
        if (len > MAX_UPLOAD_BYTES) throw IOException("日志文件过大：${len}B（上限 ${MAX_UPLOAD_BYTES}B）")
        if (token.isBlank()) throw IOException("未配置日志上传令牌")

        val safeName = sanitizeFileName(fileName).ifBlank { f.name }
        val releaseId = findReleaseId()
        val target = requestUploadTarget(releaseId = releaseId, assetName = safeName, size = len)
        putAsset(url = target.uploadUrl, file = f, totalBytes = len, onProgress = onProgress)
        confirmAsset(url = target.verifyUrl)
        AppLog.i(TAG, "upload ok repo=$repo release=$releaseTag asset=$safeName size=$len")
        return UploadResult(key = safeName, id = releaseId, sizeBytes = len)
    }

    private suspend fun findReleaseId(): String {
        releaseIdCache?.let { return it }
        val req =
            Request.Builder()
                .url("$CNB_API/$repo/-/releases")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
        val raw = okHttp.newCall(req).await().use { r ->
            val body = bodyText(r)
            if (!r.isSuccessful) throw IOException("获取日志 Release 失败：HTTP ${r.code}${messageHint(body)}")
            body
        }
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: throw IOException("获取日志 Release 失败：响应解析失败")
        var found: String? = null
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("tag_name") == releaseTag) {
                found = item.optString("id").takeIf { it.isNotBlank() }
                break
            }
        }
        val id = found ?: throw IOException("日志仓库缺少 Release：$releaseTag")
        releaseIdCache = id
        return id
    }

    private suspend fun requestUploadTarget(releaseId: String, assetName: String, size: Long): UploadTarget {
        val payload =
            JSONObject()
                .put("asset_name", assetName)
                .put("size", size)
                .put("overwrite", false)
                .toString()
        val req =
            Request.Builder()
                .url("$CNB_API/$repo/-/releases/$releaseId/asset-upload-url")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        val raw = okHttp.newCall(req).await().use { r ->
            val body = bodyText(r)
            if (!r.isSuccessful) throw IOException("获取上传地址失败：HTTP ${r.code}${messageHint(body)}")
            body
        }
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: throw IOException("上传地址响应解析失败")
        val uploadUrl = json.optString("upload_url").takeIf { it.isNotBlank() } ?: throw IOException("上传地址响应缺少 upload_url")
        val verifyUrl = json.optString("verify_url").takeIf { it.isNotBlank() } ?: throw IOException("上传地址响应缺少 verify_url")
        return UploadTarget(uploadUrl = uploadUrl, verifyUrl = verifyUrl)
    }

    private suspend fun putAsset(
        url: String,
        file: File,
        totalBytes: Long,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)?,
    ) {
        val rawBody = file.asRequestBody("application/zip".toMediaType())
        val body =
            if (onProgress == null) {
                rawBody
            } else {
                CountingRequestBody(
                    delegate = rawBody,
                    totalBytes = totalBytes,
                    onProgress = onProgress,
                )
            }
        val req =
            Request.Builder()
                .url(url)
                .put(body)
                .header("Content-Type", "application/zip")
                .build()
        okHttp.newCall(req).await().use { r ->
            val raw = bodyText(r)
            if (!r.isSuccessful) {
                AppLog.w(TAG, "put asset failed http=${r.code} body=${raw.take(200)}")
                throw IOException("上传失败：HTTP ${r.code}${messageHint(raw)}")
            }
        }
    }

    private suspend fun confirmAsset(url: String) {
        val req =
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(ByteArray(0).toRequestBody(null, 0, 0))
                .build()
        okHttp.newCall(req).await().use { r ->
            val raw = bodyText(r)
            if (!r.isSuccessful) throw IOException("确认上传失败：HTTP ${r.code}${messageHint(raw)}")
        }
    }

    private suspend fun bodyText(r: Response): String = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }

    private fun messageHint(raw: String): String {
        val msg =
            runCatching { JSONObject(raw).optString("errmsg").trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { JSONObject(raw).optString("message").trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        return msg?.let { "（$it）" }.orEmpty()
    }

    private fun sanitizeFileName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return ""
        return trimmed.replace(Regex("[\\\\/\\r\\n\\t\\u0000]"), "_").take(96)
    }

    private class CountingRequestBody(
        private val delegate: RequestBody,
        private val totalBytes: Long,
        private val onProgress: (sentBytes: Long, totalBytes: Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = delegate.contentType()

        override fun contentLength(): Long = totalBytes.takeIf { it > 0L } ?: delegate.contentLength()

        override fun writeTo(sink: BufferedSink) {
            onProgress(0L, totalBytes)

            var sent = 0L
            val forwardingSink =
                object : ForwardingSink(sink) {
                    override fun write(source: Buffer, byteCount: Long) {
                        super.write(source, byteCount)
                        sent += byteCount
                        onProgress(sent.coerceAtMost(totalBytes), totalBytes)
                    }
                }
            val buffered = forwardingSink.buffer()
            delegate.writeTo(buffered)
            buffered.flush()
        }
    }
}
