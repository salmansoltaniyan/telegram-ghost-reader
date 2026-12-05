package com.salman.telegramreader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks the GitHub Releases of this app's repo and installs a newer APK.
 * CI tags each release v1.0.<run number> and uses the same run number as versionCode.
 */
object Updater {

    data class Release(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val progress: Float) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    fun reset() {
        _state.value = State.Idle
    }

    /** Shows "checking" right away, then checks in [scope]. */
    fun startCheck(scope: kotlinx.coroutines.CoroutineScope) {
        _state.value = State.Checking
        scope.launch { check() }
    }

    private suspend fun check() {
        _state.value = try {
            val r = latestRelease()
            if (r != null && r.versionCode > BuildConfig.VERSION_CODE) State.Available(r) else State.UpToDate
        } catch (e: Exception) {
            State.Failed("بررسی آپدیت ناموفق بود: ${e.message}")
        }
    }

    /** Checks quietly; only an available update changes the state. */
    suspend fun checkSilently() {
        try {
            val r = latestRelease() ?: return
            if (r.versionCode > BuildConfig.VERSION_CODE && _state.value == State.Idle) {
                _state.value = State.Available(r)
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun latestRelease(): Release? = withContext(Dispatchers.IO) {
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode == 404) return@withContext null
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.getString("tag_name")
            val code = tag.substringAfterLast('.').toIntOrNull() ?: return@withContext null
            val assets = json.getJSONArray("assets")
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) apk = a.getString("browser_download_url")
            }
            Release(
                versionCode = code,
                name = json.optString("name", tag),
                notes = json.optString("body", ""),
                apkUrl = apk ?: return@withContext null,
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads the APK and opens the system installer. */
    suspend fun downloadAndInstall(context: Context, release: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            // Android asks once for permission to install apps from this app.
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        _state.value = State.Downloading(0f)
        try {
            val apk = withContext(Dispatchers.IO) { download(context, release.apkUrl) }
            _state.value = State.Available(release)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            _state.value = State.Failed("دانلود آپدیت ناموفق بود: ${e.message}")
        }
    }

    private fun download(context: Context, url: String): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "update.apk")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) _state.value = State.Downloading(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return out
    }
}
