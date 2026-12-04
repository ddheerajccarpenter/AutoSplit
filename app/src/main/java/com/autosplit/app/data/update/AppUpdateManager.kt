package com.autosplit.app.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.autosplit.app.BuildConfig
import com.autosplit.app.data.remote.HttpTransport
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.remote.UrlConnectionHttpTransport
import com.autosplit.app.domain.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class AppUpdateManager(
    private val manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val transport: HttpTransport = UrlConnectionHttpTransport()
) {

    val isConfigured: Boolean get() = manifestUrl.startsWith("https://", ignoreCase = true)

    suspend fun checkForUpdate(): RemoteResult<AppUpdateInfo?> {
        if (manifestUrl.isBlank()) {
            return RemoteResult.Failure(
                RemoteFailureReason.NOT_CONFIGURED,
                "Private release manifest URL is not configured in local.properties."
            )
        }
        if (!manifestUrl.startsWith("https://", ignoreCase = true)) {
            return RemoteResult.Failure(
                RemoteFailureReason.FORBIDDEN,
                "Release manifest URL must use HTTPS."
            )
        }
        return try {
            val res = transport.request(
                method = "GET",
                url = manifestUrl,
                headers = mapOf("Accept" to "application/json")
            )
            if (res.statusCode !in 200..299) {
                return RemoteResult.Failure(
                    RemoteFailureReason.SERVER_ERROR,
                    "Update check failed (${res.statusCode})."
                )
            }
            val json = JSONObject(res.body)
            val versionCode = json.getInt("versionCode")
            if (versionCode <= currentVersionCode) {
                return RemoteResult.Success(null)
            }
            val apkUrl = json.getString("apkUrl")
            if (!apkUrl.startsWith("https://", ignoreCase = true)) {
                return RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "APK download URL must use HTTPS.")
            }
            RemoteResult.Success(
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = json.getString("versionName"),
                    releaseNotes = json.optString("releaseNotes", ""),
                    apkUrl = apkUrl,
                    sha256 = json.getString("sha256").lowercase()
                )
            )
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Unable to reach update server.")
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Invalid update manifest.")
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        update: AppUpdateInfo
    ): RemoteResult<File> = withContext(Dispatchers.IO) {
        if (!update.apkUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "APK URL must use HTTPS.")
        }
        return@withContext try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "AutoSplit-v${update.versionName}.apk")
            downloadHttpsWithRedirects(update.apkUrl, outFile)
            val actualSha = sha256Hex(outFile)
            if (!actualSha.equals(update.sha256, ignoreCase = true)) {
                outFile.delete()
                return@withContext RemoteResult.Failure(
                    RemoteFailureReason.FORBIDDEN,
                    "Downloaded APK checksum verification failed."
                )
            }
            RemoteResult.Success(outFile)
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Failed to download APK.")
        }
    }

    private fun downloadHttpsWithRedirects(initialUrl: String, outFile: File) {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects <= 5) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                throw SecurityException("APK redirect target must use HTTPS.")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Redirect without Location header ($code).")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("Download failed with HTTP $code.")
                }
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects while downloading APK.")
    }

    fun launchAndroidInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    companion object {
        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                var read = input.read(buffer)
                while (read > 0) {
                    digest.update(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
