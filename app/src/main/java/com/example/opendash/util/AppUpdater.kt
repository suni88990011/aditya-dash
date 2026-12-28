package com.example.opendash.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.opendash.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A build published on the project's GitHub releases page. */
data class AppRelease(val build: Int, val title: String, val url: String, val bytes: Long, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    /** Downloaded and checked. [opened] is true once the installer has been shown. */
    data class Ready(val file: File, val opened: Boolean = false) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Updates the app from GitHub, only when the rider asks: nothing here runs by itself.
 * A download is offered to Android's installer only if it is this app, newer, and signed
 * with the same key as the installed one.
 */
object AppUpdater {
    private const val REPO = "suni88990011/aditya-dash"
    private const val ASSET_PREFIX = "https://github.com/$REPO/releases/download/"
    private const val MAX_BYTES = 200L * 1024 * 1024

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()

    fun check() {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Checking
        io.launch {
            _state.value = runCatching {
                val conn = open("https://api.github.com/repos/$REPO/releases/latest")
                try {
                    when (conn.responseCode) {
                        200 -> {
                            val r = parse(conn.inputStream.bufferedReader().use { it.readText() })
                            if (r != null && r.build > BuildConfig.VERSION_CODE) UpdateState.Available(r)
                            else UpdateState.UpToDate
                        }
                        404 -> UpdateState.UpToDate   // nothing published yet
                        else -> UpdateState.Failed("GitHub did not answer (${conn.responseCode}). Try again later.")
                    }
                } finally { conn.disconnect() }
            }.getOrElse { UpdateState.Failed("Could not check for updates. Check your internet.") }
        }
    }

    fun download(context: Context, release: AppRelease) {
        if (_state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Downloading(0)
        val app = context.applicationContext
        io.launch {
            val dir = File(app.cacheDir, "updates")
            _state.value = runCatching {
                dir.deleteRecursively(); dir.mkdirs()
                val file = File(dir, "gtf-dash.apk")
                val sha = fetch(release, file)
                val problem = when {
                    release.sha256 != null && !release.sha256.equals(sha, ignoreCase = true) ->
                        "The download is damaged. Try again."
                    else -> verify(app, file)
                }
                if (problem != null) { dir.deleteRecursively(); UpdateState.Failed(problem) }
                else UpdateState.Ready(file)
            }.getOrElse {
                dir.deleteRecursively()
                UpdateState.Failed("Download stopped. Check your internet and try again.")
            }
        }
    }

    /**
     * Hands the checked file to Android's installer, which asks the rider to confirm.
     * Android first wants permission for this app to install others; that page is opened instead
     * when it is missing, and the rider comes back and taps Install.
     */
    fun install(context: Context, file: File) {
        _state.value = UpdateState.Ready(file, opened = true)
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
        val intent = if (!allowed) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { _state.value = UpdateState.Failed("Android could not open the installer.") }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000
        setRequestProperty("User-Agent", "GTFDash/${BuildConfig.VERSION_NAME}")
        setRequestProperty("Accept", if (url.startsWith("https://api.")) "application/vnd.github+json" else "*/*")
    }

    /** Download to [file], reporting progress. Returns the file's SHA-256. */
    private fun fetch(release: AppRelease, file: File): String {
        val conn = open(release.url)
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); digest.update(buf, 0, n)
                        done += n
                        check(done <= MAX_BYTES) { "too large" }
                        if (release.bytes > 0) {
                            _state.value = UpdateState.Downloading((done * 100 / release.bytes).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            check(release.bytes <= 0 || done == release.bytes) { "incomplete" }
            return digest.digest().toHex()
        } finally { conn.disconnect() }
    }

    /** Null when the file is a newer build of this app with the same signing key. */
    @Suppress("DEPRECATION")
    private fun verify(context: Context, file: File): String? {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNATURES or
            (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)
        val new = pm.getPackageArchiveInfo(file.path, flags) ?: return "The download is not a valid app file."
        val mine = pm.getPackageInfo(context.packageName, flags)
        if (new.packageName != context.packageName) return "The download is a different app. It was not installed."
        if (new.versionCode <= mine.versionCode) return "The download is not newer than this version."
        val theirs = signers(new)
        if (theirs.isEmpty() || theirs != signers(mine)) {
            return "The download is not signed by GTF Dash. It was not installed."
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val certs = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null)
            ?: info.signatures ?: return emptySet()
        return certs.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }.toSet()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun parse(json: String): AppRelease? {
        val root = JSONObject(json)
        val build = buildNumber(root.optString("tag_name")) ?: return null
        val assets = root.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val url = a.optString("browser_download_url")
            if (!isOurApk(url)) continue
            return AppRelease(
                build, root.optString("name").ifBlank { "GTF Dash" }, url, a.optLong("size"),
                a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
            )
        }
        return null
    }

    /** Releases are tagged "build-123", 123 being the app's version code. */
    fun buildNumber(tag: String): Int? = Regex("^build-(\\d{1,9})$").find(tag)?.groupValues?.get(1)?.toInt()

    fun isOurApk(url: String): Boolean = url.startsWith(ASSET_PREFIX) && url.endsWith(".apk")
}
