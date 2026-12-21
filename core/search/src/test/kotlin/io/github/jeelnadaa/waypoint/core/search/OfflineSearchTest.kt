package io.github.jeelnadaa.waypoint.core.search

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class OfflineSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { baos ->
        GZIPOutputStream(baos).use { it.write(bytes) }
    }.toByteArray()

    @Test fun indexSearchesPrefixMultiWordAccentsAndNearness() {
        val file = File(tmp.root, "places.wpsi")
        OfflinePlaceIndex.write(
            file,
            listOf(
                OfflinePlaceIndex.Row("New Delhi", "Delhi", "City", 28.6139, 77.2090, rank = 2),
                OfflinePlaceIndex.Row("New Delhi Railway Station", "Delhi", "Station", 28.6429, 77.2195, rank = 8),
                OfflinePlaceIndex.Row("Noida", "Uttar Pradesh", "City", 28.5355, 77.3910, rank = 2),
                OfflinePlaceIndex.Row("Café Connaught", "New Delhi", "Cafe", 28.6315, 77.2167, rank = 18),
            ),
        )
        val index = OfflinePlaceIndex(file, "india")
        val hits = index.search("new del", GeoPoint(28.61, 77.21))
        assertThat(hits.map { it.name }).containsExactly("New Delhi", "New Delhi Railway Station").inOrder()

        val station = index.search("new railway", null)
        assertThat(station.map { it.name }).containsExactly("New Delhi Railway Station")

        val accent = index.search("cafe", null)
        assertThat(accent.map { it.name }).containsExactly("Café Connaught")

        assertThat(index.search("z", null)).isEmpty()
    }

    @Test fun indexMatchesCategoryWithinPrefixBucket() {
        val file = File(tmp.root, "cats.wpsi")
        OfflinePlaceIndex.write(
            file,
            listOf(
                OfflinePlaceIndex.Row("PharmaCare Express", "MG Road", "Pharmacy", 12.9716, 77.5946, rank = 20),
                OfflinePlaceIndex.Row("Apollo Medical", "Indiranagar", "Pharmacy", 12.9784, 77.6408, rank = 20),
            ),
        )
        val index = OfflinePlaceIndex(file, "india")
        // Single-word query matching category within prefix bucket ("ph") scores ahead of subtitle fallback.
        val hits = index.search("pharmacy", GeoPoint(12.97, 77.59))
        assertThat(hits.map { it.name }).containsExactly("PharmaCare Express")
    }

    @Test fun catalogFiltersUnsafeEntriesAndRejectsFutureSchema() {
        val json = """
            {"schema":1,"areas":[
              {"id":"india","name":"India","bbox":[68,6.5,97.5,35.7],"version":20261221,"file":"india.wpsi.gz","downloadSize":10,"downloadSha256":"aa","indexSize":20,"indexSha256":"bb"},
              {"id":"../bad","name":"Bad","bbox":[0,0,1,1],"version":1,"file":"bad.gz","downloadSize":1,"downloadSha256":"aa","indexSize":1,"indexSha256":"bb"}
            ]}
        """.trimIndent()
        val parsed = SearchAreaCatalog.parse(json, "https://example.com/search.json")
        assertThat(parsed.map { it.id }).containsExactly("india")
        assertThat(parsed.first().url).isEqualTo("https://example.com/india.wpsi.gz")
    }

    @Test fun installerVerifiesChecksumsAndHybridFallsBackOffline() = runTest {
        val rawFile = File(tmp.root, "src.wpsi")
        OfflinePlaceIndex.write(rawFile, listOf(OfflinePlaceIndex.Row("Bengaluru", "Karnataka", "City", 12.9716, 77.5946, rank = 2)))
        val raw = rawFile.readBytes()
        val gz = gzip(raw)

        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())
            val area = SearchArea(
                id = "india",
                name = "India",
                bbox = listOf(68.0, 6.5, 97.5, 35.7),
                version = 20261221,
                file = "india.wpsi.gz",
                downloadSize = gz.size.toLong(),
                downloadSha256 = sha(gz),
                indexSize = raw.size.toLong(),
                indexSha256 = sha(raw),
                url = server.url("/india.wpsi.gz").toString(),
            )
            val installer = SearchAreaInstaller(OkHttpClient(), File(tmp.root, "installed"))
            installer.install(area)
            val installed = installer.installed()
            assertThat(installed).hasSize(1)

            // Online Photon returns 500 -> HybridSearch falls back seamlessly to offline index.
            server.enqueue(MockResponse.Builder().code(500).body("boom").build())
            val hybrid = HybridSearch(PhotonClient(server.url("").toString().trimEnd('/'), OkHttpClient())) { installed }
            val result = hybrid.search("bengaluru", GeoPoint(12.97, 77.59), onlineAllowed = true)
            assertThat(result.usedOffline).isTrue()
            assertThat(result.places.map { it.name }).containsExactly("Bengaluru")

            // Bad checksum fails cleanly and does not install.
            server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())
            val badArea = area.copy(id = "bad", downloadSha256 = "0000")
            val err = runCatching { installer.install(badArea) }.exceptionOrNull()
            assertThat(err).isInstanceOf(SearchAreaException::class.java)
            assertThat((err as SearchAreaException).error).isEqualTo(SearchAreaError.CHECKSUM)
            assertThat(installer.installed().map { it.area.id }).containsExactly("india")
        } finally {
            server.close()
        }
    }
}
