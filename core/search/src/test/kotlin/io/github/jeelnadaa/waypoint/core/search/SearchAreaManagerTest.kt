package io.github.jeelnadaa.waypoint.core.search

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** A release that gets new places while a phone still has the old ones (or the old list). */
class SearchAreaManagerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val files = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val ranges = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.url.pathSegments.last().also { asked += it }
                val range = request.headers["Range"]?.also { ranges += it }
                if (range != null) files[name]?.let { f ->
                    val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                    return MockResponse.Builder().code(206).body(Buffer().write(f, from, f.size - from)).build()
                }
                return files[name]?.let { MockResponse.Builder().body(Buffer().write(it)).build() } ?: MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    @After fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** The release as tools/places leaves it: the new files, the new list, and no older files. */
    private fun publish(version: Int) {
        val db = ByteArray(50_000) { (it * version % 251).toByte() }
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(db) } }.toByteArray()
        files.clear()
        files["places-india-$version.db.gz.00"] = gz
        files["places.json"] = """{"schema":1,"areas":[{"id":"india","name":"India","bbox":[68,6,98,36],"version":$version,"format":${PlacesDb.FORMAT},
            "size":${db.size},"sha256":"${sha(db)}","parts":[{"file":"places-india-$version.db.gz.00","size":${gz.size},"sha256":"${sha(gz)}"}]}]}""".toByteArray()
    }

    private fun manager() = OkHttpClient().let { SearchAreaManager(SearchAreaCatalog(it, server.url("/places.json").toString()), SearchAreaInstaller(it, tmp.root), scope) }

    private suspend fun SearchAreaManager.until(what: (SearchAreasState) -> Boolean) = withTimeout(20_000) { state.first(what) }

    private suspend fun SearchAreaManager.india() = until { it.entries.isNotEmpty() && !it.loading }.entries.single()

    private suspend fun phoneWith(version: Int) {
        publish(version)
        manager().run {
            refresh()
            install(india().area)
            until { it.entries.single().installedVersion == version }
        }
    }

    @Test fun newerPlacesAreOfferedAndReplaceTheOldOnes() = runBlocking {
        phoneWith(20261222)
        publish(20261223)
        val m = manager() // the app was started again
        assertThat(m.india().installedVersion).isEqualTo(20261222) // known without internet
        m.refresh()
        val e = m.until { it.entries.single().updateAvailable }.entries.single()
        assertThat(e.area.version).isEqualTo(20261223)
        m.install(e.area)
        m.until { it.entries.single().installedVersion == 20261223 }
        assertThat(File(tmp.root, "india").list()!!.toList()).containsExactly("places-20261223.db", "area.json")
        Unit
    }

    @Test fun afterRemovingOldPlacesTheNewOnesInstallAlthoughTheListIsOld() = runBlocking {
        phoneWith(20261222)
        publish(20261223)
        val m = manager()
        m.remove("india")
        m.install(m.india().area) // still the old one: its file is gone from the release
        val e = m.until { s -> s.entries.single().let { it.progress == null && (it.installed || it.error != null) } }.entries.single()
        assertThat(e.error).isNull()
        assertThat(e.installedVersion).isEqualTo(20261223)
    }

    @Test fun aStoppedDownloadCarriesOnAndADamagedOneStartsOver() = runBlocking {
        publish(20261223)
        val name = "places-india-20261223.db.gz.00"
        val part = files[name]!!
        val kept = File(tmp.root, "india/.kept-$name").apply { parentFile!!.mkdirs() }
        kept.writeBytes(part.copyOf(part.size / 2))
        val m = manager()
        m.refresh()
        val area = m.india().area
        m.install(area)
        m.until { it.entries.single().installed }
        assertThat(ranges).containsExactly("bytes=${part.size / 2}-")
        assertThat(File(tmp.root, "india").list()!!.toList()).containsExactly("places-20261223.db", "area.json")

        m.remove("india")
        kept.parentFile!!.mkdirs()
        kept.writeBytes(ByteArray(part.size / 2)) // something else
        m.install(area)
        assertThat(m.until { it.entries.single().error != null }.entries.single().error).isEqualTo(SearchAreaError.CHECKSUM)
        assertThat(kept.exists()).isFalse()
        m.install(area)
        m.until { it.entries.single().installed }
        Unit
    }

    /** The moment the result shows, the next tap counts: here a tap lands in every one of these moments. */
    @Test fun askingAgainTheMomentTheResultShowsIsNeverIgnored() = runBlocking {
        publish(20261223)
        val m = manager()
        m.refresh()
        val area = m.india().area
        val part = files.remove("places-india-20261223.db.gz.00")!!
        val taps = java.util.concurrent.atomic.AtomicInteger()
        val jobs = java.util.concurrent.ConcurrentHashMap.newKeySet<kotlinx.coroutines.Job>()
        // Unconfined: runs inside the very update that shows the error.
        val watcher = scope.launch(Dispatchers.Unconfined) {
            m.state.collect { s ->
                if (s.entries.single().error != null && taps.get() < 50) {
                    if (taps.incrementAndGet() == 50) files["places-india-20261223.db.gz.00"] = part
                    jobs += m.install(area)
                }
            }
        }
        jobs += m.install(area)
        m.until { it.entries.single().installed }
        watcher.cancel()
        assertThat(jobs).hasSize(51)
    }

    @Test fun whatIsReallyMissingIsAnErrorAndTappingTwiceIsOneDownload() = runBlocking {
        publish(20261223)
        val m = manager()
        m.refresh()
        val area = m.india().area
        val part = files.remove("places-india-20261223.db.gz.00")!!
        m.install(area)
        assertThat(m.until { it.entries.single().error != null }.entries.single().error).isEqualTo(SearchAreaError.NETWORK)
        files["places-india-20261223.db.gz.00"] = part
        asked.clear()
        m.install(area)
        m.install(area)
        m.until { it.entries.single().installed }
        assertThat(asked).containsExactly("places-india-20261223.db.gz.00")
        Unit
    }
}
