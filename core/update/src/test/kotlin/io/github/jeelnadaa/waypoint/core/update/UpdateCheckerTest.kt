package io.github.jeelnadaa.waypoint.core.update

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class UpdateCheckerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val apkBytes = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
    private var updateJson = ""

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val base = server.url("").toString().trimEnd('/')
                return when (request.url.encodedPath) {
                    "/repos/me/app/releases/latest" -> MockResponse.Builder().body(
                        """{"tag_name":"v0.1.42","assets":[
                           {"name":"app-release.apk","browser_download_url":"$base/dl/app-release.apk"},
                           {"name":"update.json","browser_download_url":"$base/dl/update.json"}]}""",
                    ).build()
                    "/dl/update.json" -> MockResponse.Builder().body(updateJson).build()
                    "/dl/app-release.apk" -> MockResponse.Builder().body(Buffer().write(apkBytes)).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.close()

    private fun checker(current: Int) = UpdateChecker(OkHttpClient(), "me/app", current, server.url("").toString().trimEnd('/'))

    private fun info(code: Int, hash: String = sha) =
        """{"versionCode":$code,"versionName":"0.1.$code","sha256":"$hash","notes":"Faster search","minSupportedVersionCode":1}"""

    @Test fun newerVersionIsOffered() = runTest {
        updateJson = info(42)
        val update = checker(current = 40).check()
        assertThat(update).isNotNull()
        assertThat(update!!.info.versionName).isEqualTo("0.1.42")
        assertThat(update.apkUrl).endsWith("/dl/app-release.apk")
    }

    @Test fun sameOrOlderVersionIsNotOffered() = runTest {
        updateJson = info(42)
        assertThat(checker(current = 42).check()).isNull()
        assertThat(checker(current = 50).check()).isNull()
    }

    @Test fun downloadVerifiesChecksum() = runTest {
        updateJson = info(42)
        val update = checker(40).check()!!
        val file = checker(40).download(update, tmp.root.resolve("u/app.apk"))
        assertThat(file.readBytes()).isEqualTo(apkBytes)
    }

    @Test fun corruptDownloadIsRejectedAndDeleted() = runTest {
        updateJson = info(42, hash = "00".repeat(32))
        val update = checker(40).check()!!
        val dest = tmp.root.resolve("bad.apk")
        val e = runCatching { checker(40).download(update, dest) }.exceptionOrNull()
        assertThat(e).isInstanceOf(UpdateException::class.java)
        assertThat(dest.exists()).isFalse()
    }

    @Test fun releaseWithoutAssetsIsAnError() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse.Builder().body("""{"assets":[]}""").build()
        }
        val e = runCatching { checker(1).check() }.exceptionOrNull()
        assertThat(e).isInstanceOf(UpdateException::class.java)
    }
}
