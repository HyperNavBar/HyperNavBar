package cn.ianzb.hypernavbar

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

object UpdateChecker {

    private const val REPO = "HyperNavBar/HyperNavBar"
    private const val APK_NAME_PREFIX = "HyperNavBar"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val RELEASES_URL = "https://github.com/$REPO/releases"

    data class UpdateInfo(
        val currentVersion: String,
        val latestVersion: String,
        val releaseUrl: String,
        val releaseName: String,
        val releaseNotes: String,
        val hasUpdate: Boolean,
        val apk: ReleaseApk? = null,
    )

    data class ReleaseApk(val url: String, val size: Long)

    suspend fun checkForUpdate(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val currentVersion = currentVersion(context)
            val conn = URL(API_URL).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "HyperNavBar/$currentVersion")
                conn.setRequestProperty("Accept", "application/vnd.github+json")

                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    throw Exception("HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val latestVersion = tag.removePrefix("v").removePrefix("V").ifEmpty { currentVersion }
                val assets = json.optJSONArray("assets")
                val apk = (0 until (assets?.length() ?: 0)).firstNotNullOfOrNull { index ->
                    val asset = assets?.optJSONObject(index) ?: return@firstNotNullOfOrNull null
                    val url = asset.optString("browser_download_url")
                    val name = asset.optString("name")
                    if ((name == "${APK_NAME_PREFIX}_$tag.apk" ||
                            name == "${APK_NAME_PREFIX}_$latestVersion.apk") &&
                        url.startsWith("$RELEASES_URL/download/")
                    ) ReleaseApk(url, asset.optLong("size")) else null
                }
                UpdateInfo(
                    currentVersion = currentVersion,
                    latestVersion = latestVersion,
                    releaseUrl = json.optString("html_url", RELEASES_URL).ifEmpty { RELEASES_URL },
                    releaseName = json.optString("name", latestVersion),
                    releaseNotes = json.optString("body", ""),
                    hasUpdate = isNewerVersion(latestVersion, currentVersion),
                    apk = apk,
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    internal suspend fun downloadApk(
        context: Context,
        asset: ReleaseApk,
        onProgress: suspend (Int?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        require(asset.url.startsWith("$RELEASES_URL/download/"))
        val directory = File(context.cacheDir, "updates")
        check(directory.isDirectory || directory.mkdirs())
        val file = File.createTempFile("update-", ".apk", directory)
        val connection = URL(asset.url).openConnection() as HttpURLConnection
        var completed = false
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            check(connection.responseCode == HttpURLConnection.HTTP_OK)
            val total = asset.size.takeIf { it > 0 } ?: connection.contentLengthLong
            var received = 0L
            var lastPercent = if (total > 0) 0 else null
            onProgress(lastPercent)
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        if (total > 0) {
                            check(received <= total)
                            val percent = (received * 100 / total).toInt()
                            if (percent != lastPercent) {
                                onProgress(percent)
                                lastPercent = percent
                            }
                        }
                    }
                }
            }
            check(received > 0 && (total <= 0 || received == total))
            val archive = context.packageManager.getPackageArchiveInfo(file.path, 0)
            check(archive?.packageName == context.packageName)
            check(isNewerVersion(archive?.versionName.orEmpty(), currentVersion(context)))
            coroutineContext.ensureActive()
            completed = true
            file
        } finally {
            connection.disconnect()
            if (!completed) file.delete()
        }
    }

    fun currentVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }

    fun isNewerVersion(latest: String, current: String): Boolean {
        val l = latest.trim().removePrefix("v").removePrefix("V")
        val c = current.trim().removePrefix("v").removePrefix("V")
        if (l == c) return false
        val lp = l.split(Regex("[.\\-+]"))
        val cp = c.split(Regex("[.\\-+]"))
        for (i in 0 until maxOf(lp.size, cp.size)) {
            val lv = lp.getOrNull(i)?.toIntOrNull() ?: 0
            val cv = cp.getOrNull(i)?.toIntOrNull() ?: 0
            if (lv != cv) return lv > cv
        }
        return false
    }
}
