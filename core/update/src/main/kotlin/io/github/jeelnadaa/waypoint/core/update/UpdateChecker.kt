package io.github.jeelnadaa.waypoint.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** update.json, published with every release (SPEC.md §8). */
@Serializable
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val sha256: String,
    val notes: String = "",
    val minSupportedVersionCode: Int = 1,
)

data class AvailableUpdate(val info: UpdateInfo, val apkUrl: String)

class UpdateException(message: String) : IOException(message)

/** Reads the latest GitHub Release of [repo] ("owner/name"). Public repos need no token. */
class UpdateChecker(
    private val http: OkHttpClient,
    private val repo: String,
    private val currentVersionCode: Int,
    private val apiBase: String = "https://api.github.com",
) {
    suspend fun check(): AvailableUpdate? {
        val release = get("$apiBase/repos/$repo/releases/latest", "application/vnd.github+json")
        val assets = json.parseToJsonElement(release).jsonObject["assets"]?.jsonArray.orEmpty()
        fun url(name: String) = assets.map { it.jsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == name }
            ?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
        val infoUrl = url(UPDATE_JSON) ?: throw UpdateException("Release has no $UPDATE_JSON")
        val apkUrl = url(APK) ?: throw UpdateException("Release has no $APK")
        val info = json.decodeFromString(UpdateInfo.serializer(), get(infoUrl, "application/json"))
        return if (info.versionCode > currentVersionCode) AvailableUpdate(info, apkUrl) else null
    }

    /** Downloads the APK to [dest] and verifies its SHA-256. A mismatch deletes the file and throws. */
    suspend fun download(update: AvailableUpdate, dest: File, onProgress: (Float) -> Unit = {}): File {
        val response = call(Request.Builder().url(update.apkUrl).build())
        response.use { r ->
            if (!r.isSuccessful) throw UpdateException("Download failed (${r.code})")
            withContext(Dispatchers.IO) {
                dest.parentFile?.mkdirs()
                val digest = MessageDigest.getInstance("SHA-256")
                val total = r.body.contentLength().takeIf { it > 0 }
                var read = 0L
                r.body.byteStream().use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            read += n
                            if (total != null) onProgress(read.toFloat() / total)
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(update.info.sha256, ignoreCase = true)) {
                    dest.delete()
                    throw UpdateException("Downloaded file does not match its checksum")
                }
            }
        }
        return dest
    }

    private suspend fun get(url: String, accept: String): String {
        val response = call(Request.Builder().url(url).header("Accept", accept).build())
        response.use {
            if (!it.isSuccessful) throw UpdateException("GitHub returned ${it.code} for $url")
            return it.body.string()
        }
    }

    private suspend fun call(request: Request): Response = suspendCancellableCoroutine { cont ->
        val c = http.newCall(request)
        cont.invokeOnCancellation { runCatching { c.cancel() } }
        c.enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) = cont.resume(response)
            override fun onFailure(call: Call, e: IOException) { if (!cont.isCancelled) cont.resumeWithException(e) }
        })
    }

    companion object {
        const val APK = "app-release.apk"
        const val UPDATE_JSON = "update.json"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
