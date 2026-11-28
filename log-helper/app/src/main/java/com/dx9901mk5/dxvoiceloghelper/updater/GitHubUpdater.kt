package com.dx9901mk5.dxvoiceloghelper.updater

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val body: String,
    val apkName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val hasUpdate: Boolean
)

data class DownloadProgress(
    val fraction: Float,
    val downloadedBytes: Long,
    val totalBytes: Long
)

sealed interface UpdateCheckResult {
    data class Success(val info: ReleaseInfo) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Checks GitHub Releases for newer DxVoice-LogHelper APKs, downloads with live progress,
 * verifies package identity, and hands off to Android's Package Installer.
 */
class GitHubUpdater(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    fun parseOwnerRepo(repoUrl: String): Pair<String, String>? {
        val cleaned = repoUrl.trim().removeSuffix("/").removeSuffix(".git")
        val regex = Regex("""^https?://github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$""")
        val match = regex.matchEntire(cleaned) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    suspend fun checkLatestRelease(
        repoUrl: String = BuildConfig.GITHUB_REPO_URL
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val ownerRepo = parseOwnerRepo(repoUrl)
            ?: return@withContext UpdateCheckResult.Error("GitHub 倉庫網址格式無效")

        val apiUrl = "https://api.github.com/repos/${ownerRepo.first}/${ownerRepo.second}/releases?per_page=30"
        val request = Request.Builder()
            .url(apiUrl)
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("User-Agent", "DxVoice-LogHelper/${BuildConfig.VERSION_NAME}")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        404 -> "GitHub 專案尚未發佈任何 Release"
                        403 -> "GitHub API 請求頻率受限，請稍後再試"
                        else -> "HTTP ${response.code}"
                    }
                    return@withContext UpdateCheckResult.Error(hint)
                }

                val releases = JSONArray(raw)
                var bestRelease: ReleaseInfo? = null
                var bestVersionParts: List<Int>? = null

                for (r in 0 until releases.length()) {
                    val json = releases.optJSONObject(r) ?: continue
                    if (json.optBoolean("draft", false)) continue

                    val tag = json.optString("tag_name")
                    val isHelperTag = tag.startsWith(HELPER_TAG_PREFIX, ignoreCase = true)

                    var apkName: String? = null
                    var apkUrl: String? = null
                    var apkSize = 0L
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val name = asset.optString("name")
                            val matchesHelperApk = name.endsWith(".apk", ignoreCase = true) &&
                                (name.contains("LogHelper", ignoreCase = true) || isHelperTag)
                            if (matchesHelperApk) {
                                apkName = name
                                apkUrl = asset.optString("browser_download_url")
                                apkSize = asset.optLong("size", 0L)
                                break
                            }
                        }
                    }

                    if (!isHelperTag && apkUrl == null) continue

                    val normalizedTag = normalizeHelperTag(tag)
                    val versionParts = parseSemver(normalizedTag)
                    if (bestVersionParts == null || compareSemver(versionParts, bestVersionParts) > 0) {
                        bestVersionParts = versionParts
                        bestRelease = ReleaseInfo(
                            tagName = normalizedTag,
                            title = json.optString("name").ifBlank { normalizedTag },
                            body = json.optString("body"),
                            apkName = apkName,
                            apkDownloadUrl = apkUrl,
                            apkSizeBytes = apkSize,
                            htmlUrl = json.optString("html_url").ifBlank { repoUrl },
                            hasUpdate = isNewerVersion(normalizedTag, BuildConfig.VERSION_NAME)
                        )
                    }
                }

                val matched = bestRelease
                    ?: return@withContext UpdateCheckResult.Error("尚未於 GitHub 找到 DxVoice 診斷助手版本（log-helper-v*）")

                UpdateCheckResult.Success(matched)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.localizedMessage ?: "檢查更新失敗，請確認網路連線")
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        expectedTotalBytes: Long = 0L,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updatesDir, "DxVoice-LogHelper-update.apk.tmp")
            val apkFile = File(updatesDir, "DxVoice-LogHelper-update.apk")
            if (tempFile.exists()) tempFile.delete()
            if (apkFile.exists()) apkFile.delete()

            val request = Request.Builder()
                .url(downloadUrl)
                .addHeader("User-Agent", "DxVoice-LogHelper/${BuildConfig.VERSION_NAME}")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("下載失敗（HTTP ${response.code}）"))
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("伺服器未回傳檔案內容"))
                val total = body.contentLength().let { if (it > 0L) it else expectedTotalBytes }

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReportMs = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 80L || (total > 0L && downloaded >= total)) {
                                lastReportMs = now
                                val frac = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else -1f
                                onProgress(DownloadProgress(frac, downloaded, total))
                            }
                        }
                        onProgress(DownloadProgress(1f, downloaded, if (total > 0L) total else downloaded))
                    }
                }
            }

            if (!tempFile.renameTo(apkFile)) {
                tempFile.copyTo(apkFile, overwrite = true)
                tempFile.delete()
            }

            val pkgInfo = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            if (pkgInfo != null) {
                if (pkgInfo.packageName != context.packageName) {
                    apkFile.delete()
                    return@withContext Result.failure(IllegalStateException("下載的 APK 套件名稱不符，已取消安裝"))
                }
                val remoteCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
                if (remoteCode <= BuildConfig.VERSION_CODE.toLong()) {
                    apkFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("遠端 APK 版本 (${pkgInfo.versionName}) 與目前版本相同或較舊")
                    )
                }
            }

            Result.success(apkFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        return compareSemver(parseSemver(remoteTag), parseSemver(currentVersion)) > 0
    }

    private fun compareSemver(a: List<Int>, b: List<Int>): Int {
        val count = maxOf(a.size, b.size, 3)
        for (i in 0 until count) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun normalizeHelperTag(rawTag: String): String {
        val trimmed = rawTag.trim()
        val stripped = if (trimmed.startsWith(HELPER_TAG_PREFIX, ignoreCase = true)) {
            trimmed.substring(HELPER_TAG_PREFIX.length)
        } else {
            trimmed
        }
        return if (stripped.startsWith("v", ignoreCase = true)) stripped else "v$stripped"
    }

    private fun parseSemver(raw: String): List<Int> {
        val clean = normalizeHelperTag(raw).substringBefore('-').substringBefore('+')
        return Regex("""\d+""").findAll(clean).map { it.value.toIntOrNull() ?: 0 }.toList()
    }

    companion object {
        private const val HELPER_TAG_PREFIX = "log-helper-"
    }
}
