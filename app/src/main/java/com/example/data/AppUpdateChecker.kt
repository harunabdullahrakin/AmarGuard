package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isUpdateAvailable: Boolean,
    val releaseName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val releasePageUrl: String
)

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val info: AppUpdateInfo? = null,
    val errorMessage: String? = null,
    val dismissedVersion: String? = null,
    val lastCheckedAtMs: Long = 0L
) {
    val hasUpdate: Boolean
        get() = info?.isUpdateAvailable == true

    val shouldPromptUser: Boolean
        get() = hasUpdate && info?.latestVersion != dismissedVersion
}

/**
 * Checks GitHub Releases (`releases/latest`) for newer AmarGuard APK versions.
 * Play-Policy compliant: does not request REQUEST_INSTALL_PACKAGES or dynamically load code;
 * hands off validated HTTPS GitHub download URLs to the system browser via Intent.ACTION_VIEW.
 */
object AppUpdateChecker {

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 12_000

    fun currentVersionName(): String = BuildConfig.VERSION_NAME.ifBlank { "1.0.0" }

    fun githubRepo(): String = BuildConfig.GITHUB_REPO
        .trim()
        .removePrefix("https://github.com/")
        .removeSuffix(".git")
        .trim('/')
        .ifBlank { "harunabdullahrakin/selfguard" }

    fun compareSemver(latest: String, current: String): Int {
        val a = parseVersionParts(latest)
        val b = parseVersionParts(current)
        val len = maxOf(a.size, b.size, 3)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return if (av > bv) 1 else -1
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
        return cleaned.split(".").map { part ->
            part.filter { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    fun isSafeGitHubUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" ||
            host.endsWith(".github.com") ||
            host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
    }

    suspend fun checkLatestRelease(): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val repo = githubRepo()
            val current = currentVersionName()
            val url = URL("https://api.github.com/repos/$repo/releases/latest")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AmarGuard-Android/$current")
            }

            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val bodyText = stream?.use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
                }.orEmpty()

                if (code == 404) {
                    return@runCatching AppUpdateInfo(
                        currentVersion = current,
                        latestVersion = current,
                        isUpdateAvailable = false,
                        releaseName = "v$current",
                        releaseNotes = "",
                        apkDownloadUrl = "",
                        releasePageUrl = "https://github.com/$repo/releases"
                    )
                }

                if (code !in 200..299) {
                    val apiMsg = runCatching { JSONObject(bodyText).optString("message") }.getOrNull()
                    throw IllegalStateException(
                        apiMsg?.takeIf { it.isNotBlank() } ?: "Update check failed (HTTP $code)"
                    )
                }

                val json = JSONObject(bodyText)
                val tagName = json.optString("tag_name", "").trim()
                val latestVersion = tagName.removePrefix("v").removePrefix("V").ifBlank { current }
                val releaseName = json.optString("name", tagName).ifBlank { "AmarGuard v$latestVersion" }
                val releaseNotes = json.optString("body", "").take(1000)
                val releasePageUrl = json.optString("html_url", "https://github.com/$repo/releases/latest")
                    .takeIf { isSafeGitHubUrl(it) }
                    ?: "https://github.com/$repo/releases/latest"

                var apkUrl = ""
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    var fallbackApk = ""
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val dlUrl = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && isSafeGitHubUrl(dlUrl)) {
                            if (name.contains("AmarGuard", ignoreCase = true)) {
                                apkUrl = dlUrl
                                break
                            } else if (fallbackApk.isEmpty()) {
                                fallbackApk = dlUrl
                            }
                        }
                    }
                    if (apkUrl.isEmpty()) apkUrl = fallbackApk
                }

                val isNewer = compareSemver(latestVersion, current) > 0
                AppUpdateInfo(
                    currentVersion = current,
                    latestVersion = latestVersion,
                    isUpdateAvailable = isNewer,
                    releaseName = releaseName,
                    releaseNotes = releaseNotes,
                    apkDownloadUrl = apkUrl.ifBlank { releasePageUrl },
                    releasePageUrl = releasePageUrl
                )
            } finally {
                conn.disconnect()
            }
        }
    }
}
