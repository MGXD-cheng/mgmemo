package com.mgmemo.app.data

import android.util.Log
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** 从 GitHub Release 拿到的更新信息 */
data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long,
    val htmlUrl: String
)

/**
 * GitHub 更新检查器。
 *
 * 设计要点：
 * 1. 解析与版本比较是**纯函数**，可以脱离网络单测（GitHub 返回格式变了能立刻发现）；
 * 2. 网络按可用性降级：先直连 api.github.com，失败再走 gh-proxy 镜像
 *    （国内直连 api.github.com 经常 000 超时，实测镜像更稳）；
 * 3. APK 下载同样支持镜像 + 校验 PK 魔数，避免拿到一坨 HTML 错误页当安装包。
 */
object UpdateChecker {

    const val REPO = "MGXD-cheng/mgmemo"

    /** 检查更新的接口地址，按顺序降级 */
    val apiEndpoints: List<String> = listOf(
        "https://api.github.com/repos/$REPO/releases/latest",
        "https://gh-proxy.com/https://api.github.com/repos/$REPO/releases/latest"
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // ==================== 纯函数（可单测） ====================

    /** "v2.3" → "2.3" */
    fun normalize(version: String): String =
        version.trim().removePrefix("v").removePrefix("V").trim()

    /** 取版本号里的数字（"2.3-beta" → 2.3） */
    private fun numericParts(version: String): List<Int> =
        normalize(version)
            .split(".", "-", "+", " ")
            .map { seg -> seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /**
     * 比较版本号：a < b 返回负数，相等 0，a > b 正数。
     * 缺失的段按 0 处理，所以 "2.3" == "2.3.0"，且 "2.10" > "2.9"。
     */
    fun compareVersions(a: String, b: String): Int {
        val pa = numericParts(a)
        val pb = numericParts(b)
        val size = maxOf(pa.size, pb.size)
        for (i in 0 until size) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** 远端版本是否比本地新 */
    fun isNewer(remote: String, local: String): Boolean = compareVersions(remote, local) > 0

    /** 解析 GitHub Release JSON；解析不出 APK 附件时返回 null */
    fun parseRelease(json: String): UpdateInfo? {
        if (json.isBlank()) return null
        return try {
            val root = JsonParser.parseString(json).asJsonObject
            val tag = root.get("tag_name")?.asString.orEmpty()
            val notes = root.get("body")?.asString.orEmpty()
            val htmlUrl = root.get("html_url")?.asString.orEmpty()
            val title = root.get("name")?.asString?.takeIf { it.isNotBlank() } ?: tag
            val assets = root.getAsJsonArray("assets") ?: return null
            var apkUrl = ""
            var apkName = ""
            var size = 0L
            for (element in assets) {
                val obj = element.asJsonObject
                val name = obj.get("name")?.asString.orEmpty()
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                apkName = name
                apkUrl = obj.get("browser_download_url")?.asString.orEmpty()
                size = obj.get("size")?.asLong ?: 0L
                break
            }
            if (apkUrl.isBlank()) return null
            UpdateInfo(
                versionName = normalize(tag),
                tagName = tag,
                title = title,
                notes = notes.trim(),
                apkUrl = apkUrl,
                apkName = apkName,
                sizeBytes = size,
                htmlUrl = htmlUrl
            )
        } catch (e: Exception) {
            Log.e("MGMemo", "解析 Release 失败", e)
            null
        }
    }

    /** APK 下载地址的候选列表：镜像优先（国内更稳），直连兜底 */
    fun downloadUrls(apkUrl: String): List<String> = when {
        apkUrl.startsWith("https://github.com/") -> listOf(
            "https://gh-proxy.com/$apkUrl",
            apkUrl
        )

        apkUrl.isBlank() -> emptyList()
        else -> listOf(apkUrl)
    }

    // ==================== 网络（调用方负责放到 IO 线程） ====================

    /** 检查最新 Release；全部端点失败时返回失败原因 */
    fun fetchLatest(): Result<UpdateInfo> {
        var lastError = "网络不可用"
        for (url in apiEndpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MGMemo-Android")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = "HTTP ${response.code}"
                        return@use
                    }
                    val body = response.body?.string().orEmpty()
                    val info = parseRelease(body)
                    if (info != null) return Result.success(info)
                    lastError = "返回内容不是有效的 Release"
                }
            } catch (e: Exception) {
                Log.e("MGMemo", "检查更新失败：$url", e)
                lastError = e.message ?: "连接失败"
            }
        }
        return Result.failure(IllegalStateException(lastError))
    }

    /**
     * 下载 APK 到 [dest]。
     * @param onProgress (已下载字节, 总字节，未知时为 0)
     */
    fun downloadApk(
        info: UpdateInfo,
        dest: File,
        onProgress: (Long, Long) -> Unit
    ): Result<File> {
        var lastError = "下载失败"
        for (url in downloadUrls(info.apkUrl)) {
            try {
                val request = Request.Builder().url(url).header("User-Agent", "MGMemo-Android").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = "HTTP ${response.code}"
                        return@use
                    }
                    val body = response.body ?: run {
                        lastError = "响应为空"
                        return@use
                    }
                    val total = if (body.contentLength() > 0) body.contentLength() else info.sizeBytes
                    dest.parentFile?.mkdirs()
                    var written = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(dest).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                written += read
                                onProgress(written, total)
                            }
                            output.flush()
                        }
                    }
                    if (written <= 0L) {
                        lastError = "下载内容为空"
                        dest.delete()
                        return@use
                    }
                    // 校验 APK 魔数（PK\x03\x04），防止把错误页当成安装包
                    if (!looksLikeApk(dest)) {
                        lastError = "文件不完整（不是有效 APK）"
                        dest.delete()
                        return@use
                    }
                    return Result.success(dest)
                }
            } catch (e: Exception) {
                Log.e("MGMemo", "下载 APK 失败：$url", e)
                lastError = e.message ?: "下载异常"
            }
        }
        return Result.failure(IllegalStateException(lastError))
    }

    /** 判断文件是否以 ZIP 头 PK 开头 */
    fun looksLikeApk(file: File): Boolean = try {
        if (!file.exists() || file.length() < 4) {
            false
        } else {
            val head = ByteArray(2)
            file.inputStream().use { it.read(head) }
            head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        }
    } catch (e: Exception) {
        false
    }
}
