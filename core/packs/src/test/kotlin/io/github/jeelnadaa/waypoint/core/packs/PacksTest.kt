package io.github.jeelnadaa.waypoint.core.packs

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class PacksTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private fun zip(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z -> files.forEach { (name, data) -> z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() } }
    }.toByteArray()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val events = listOf("depart", "turn_left", "turn_right", "arrive_soon", "arrive", "arrive_stop", "reroute")

    private fun voiceFiles(id: String, withSource: Boolean = true): Map<String, ByteArray> {
        val lines = events.joinToString(",") { """"$it":{"now":[{"file":"clips/$it.ogg","text":"Line $it"}]}""" }
        return buildMap {
            put("voice.json", """{"schema":1,"id":"$id","name":"Test","lines":{$lines}}""".toByteArray())
            events.forEach { put("clips/$it.ogg", ByteArray(300) { 1 }) }
            if (withSource) put("SOURCE.md", "Original voice, not cloned.".toByteArray())
        }
    }

    private fun info(kind: PackKind, id: String, bytes: ByteArray, version: Int = 1, sha: String = sha(bytes), minApp: Int = 0) =
        PackInfo(kind, id, id, version = version, minApp = minApp, size = bytes.size.toLong(), sha256 = sha, file = "$id.zip",
            url = server.url("/$id.zip").toString())

    private fun serve(bytes: ByteArray) = server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())

    private fun installer() = PackInstaller(http, tmp.root, appVersion = 10)

    @Test fun catalogResolvesFilesAndDropsUnsafeEntries() {
        val json = """{"schema":1,"packs":[
            {"kind":"voice","id":"outlaw","name":"Outlaw","theme":"frontier","version":2,"size":10,"sha256":"ab","file":"voice-outlaw-2.zip"},
            {"kind":"theme","id":"../evil","name":"x","version":1,"size":10,"sha256":"ab","file":"x.zip"},
            {"kind":"theme","id":"ok","name":"x","version":1,"size":10,"sha256":"ab","file":"../x.zip"},
            {"kind":"theme","id":"neon","name":"Neon","version":1,"size":10,"sha256":"ab","file":"theme-neon-1.zip","extra":true}]}"""
        val packs = PackCatalog.parse(json, "https://github.com/o/r/releases/download/packs/packs.json")
        assertThat(packs.map { it.id }).containsExactly("outlaw", "neon").inOrder()
        assertThat(packs[0].url).isEqualTo("https://github.com/o/r/releases/download/packs/voice-outlaw-2.zip")
        assertThat(packs[0].theme).isEqualTo("frontier")
        val e = assertThrows(PackException::class.java) { PackCatalog.parse("""{"schema":9,"packs":[]}""", "https://x/packs.json") }
        assertThat(e.error).isEqualTo(PackError.TOO_NEW)
    }

    @Test fun installsAVerifiedVoicePackAtomically() = runTest {
        val bytes = zip(voiceFiles("outlaw"))
        serve(bytes)
        val progress = mutableListOf<Float>()
        installer().install(info(PackKind.VOICE, "outlaw", bytes, version = 3)) { progress += it }
        val dir = File(tmp.root, "voices/outlaw")
        assertThat(File(dir, "voice.json").isFile).isTrue()
        assertThat(File(dir, "clips/turn_left.ogg").length()).isEqualTo(300)
        assertThat(installer().installed()).containsExactly("voices/outlaw", 3)
        assertThat(progress.last()).isEqualTo(1f)
        assertThat(File(tmp.root, "voices").list()!!.toList()).containsExactly("outlaw") // no .partial left behind
    }

    @Test fun upgradeReplacesTheOldVersion() = runTest {
        val v1 = zip(voiceFiles("outlaw") + ("clips/old.ogg" to ByteArray(10)))
        serve(v1); installer().install(info(PackKind.VOICE, "outlaw", v1, version = 1))
        val v2 = zip(voiceFiles("outlaw"))
        serve(v2); installer().install(info(PackKind.VOICE, "outlaw", v2, version = 2))
        assertThat(File(tmp.root, "voices/outlaw/clips/old.ogg").exists()).isFalse()
        assertThat(installer().installed()["voices/outlaw"]).isEqualTo(2)
    }

    @Test fun rejectsAChecksumMismatchAndKeepsNothing() = runTest {
        val bytes = zip(voiceFiles("outlaw"))
        serve(bytes)
        val e = runCatching { installer().install(info(PackKind.VOICE, "outlaw", bytes, sha = "00".repeat(32))) }.exceptionOrNull()
        assertThat((e as PackException).error).isEqualTo(PackError.CHECKSUM)
        assertThat(File(tmp.root, "voices/outlaw").exists()).isFalse()
    }

    @Test fun rejectsZipsThatEscapeThePackFolder() = runTest {
        val bytes = zip(voiceFiles("outlaw") + ("../../evil.txt" to "x".toByteArray()))
        serve(bytes)
        val e = runCatching { installer().install(info(PackKind.VOICE, "outlaw", bytes)) }.exceptionOrNull()
        assertThat((e as PackException).error).isEqualTo(PackError.INVALID)
        assertThat(File(tmp.root.parentFile, "evil.txt").exists()).isFalse()
        assertThat(File(tmp.root, "voices/outlaw").exists()).isFalse()
    }

    @Test fun rejectsPacksThatFailValidation() = runTest {
        val bytes = zip(voiceFiles("outlaw", withSource = false))
        serve(bytes)
        val e = runCatching { installer().install(info(PackKind.VOICE, "outlaw", bytes)) }.exceptionOrNull()
        assertThat((e as PackException).message).contains("SOURCE.md")
        val wrongId = zip(voiceFiles("hustler"))
        serve(wrongId)
        val e2 = runCatching { installer().install(info(PackKind.VOICE, "outlaw", wrongId)) }.exceptionOrNull()
        assertThat((e2 as PackException).error).isEqualTo(PackError.INVALID)
    }

    @Test fun refusesPacksForANewerApp() = runTest {
        val bytes = zip(voiceFiles("outlaw"))
        val e = runCatching { installer().install(info(PackKind.VOICE, "outlaw", bytes, minApp = 99)) }.exceptionOrNull()
        assertThat((e as PackException).error).isEqualTo(PackError.TOO_NEW)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test fun aThemePackFindsItsOwnMapPicturesOnThePhone() = runTest {
        val src = File("../../packs/themes/neon")
        val bytes = zip(src.walk().filter { it.isFile }.associate { it.relativeTo(src).invariantSeparatorsPath to it.readBytes() })
        serve(bytes)
        installer().install(info(PackKind.THEME, "neon", bytes).copy(url = server.url("/neon.zip").toString()))
        val home = File(tmp.root, "themes/neon")
        val style = File(home, "style.json").readText()
        assertThat(style).doesNotContain("wp-pack://")
        assertThat(style).contains("file://${home.absolutePath}/sprite")
        assertThat(File(home, "sprite@2x.png").isFile).isTrue()
    }

    @Test fun installsARealThemePack() = runTest {
        val src = File("../../app/src/main/assets/themes/street")
        val files = src.walkTopDown().filter { it.isFile }.associate { it.relativeTo(src).invariantSeparatorsPath to it.readBytes() }
        val bytes = zip(files)
        serve(bytes)
        installer().install(info(PackKind.THEME, "street", bytes))
        assertThat(File(tmp.root, "themes/street/fonts/display.ttf").isFile).isTrue()
    }

    @Test fun managerListsInstallsReportsAndRemoves() = runTest(UnconfinedTestDispatcher()) {
        val bytes = zip(voiceFiles("outlaw"))
        val catalogJson = """{"schema":1,"packs":[{"kind":"voice","id":"outlaw","name":"Outlaw","version":1,
            "size":${bytes.size},"sha256":"${sha(bytes)}","file":"outlaw.zip"}]}"""
        server.enqueue(MockResponse.Builder().body(catalogJson).build())
        serve(bytes)
        val changed = mutableListOf<PackKind>()
        val manager = PackManager(PackCatalog(http, server.url("/packs.json").toString()), installer(), this) { changed += it }
        manager.ensure(PackKind.VOICE, "outlaw")
        val entry = manager.state.value.find(PackKind.VOICE, "outlaw")!!
        assertThat(entry.installed).isTrue()
        assertThat(entry.progress).isNull()
        assertThat(changed).containsExactly(PackKind.VOICE)
        manager.remove(PackKind.VOICE, "outlaw")
        assertThat(manager.state.value.find(PackKind.VOICE, "outlaw")!!.installed).isFalse()
    }

    @Test fun onlyInstalledPacksAreBroughtUpToDate() = runTest(UnconfinedTestDispatcher()) {
        val old = zip(voiceFiles("outlaw"))
        serve(old); installer().install(info(PackKind.VOICE, "outlaw", old, version = 1))
        val new = zip(voiceFiles("outlaw") + ("clips/extra.ogg" to ByteArray(300) { 2 }))
        fun row(id: String) = """{"kind":"voice","id":"$id","name":"$id","version":2,"size":${new.size},"sha256":"${sha(new)}","file":"$id.zip"}"""
        server.enqueue(MockResponse.Builder().body("""{"schema":1,"packs":[${row("sage")},${row("outlaw")}]}""").build())
        serve(new)
        val manager = PackManager(PackCatalog(http, server.url("/packs.json").toString()), installer(), this) {}
        manager.updateInstalled()
        assertThat(manager.state.value.find(PackKind.VOICE, "outlaw")!!.installedVersion).isEqualTo(2)
        assertThat(manager.state.value.find(PackKind.VOICE, "sage")!!.installed).isFalse() // never downloads what was not asked for
        assertThat(File(tmp.root, "voices/outlaw/clips/extra.ogg").isFile).isTrue()
    }

    @Test fun aPackThatWasReplacedSinceTheListWasReadInstallsInItsNewVersion() = runTest(UnconfinedTestDispatcher()) {
        val new = zip(voiceFiles("outlaw") + ("clips/extra.ogg" to ByteArray(300) { 2 }))
        fun list(version: Int, bytes: ByteArray) = server.enqueue(MockResponse.Builder().body(
            """{"schema":1,"packs":[{"kind":"voice","id":"outlaw","name":"Outlaw","version":$version,"size":${bytes.size},"sha256":"${sha(bytes)}","file":"outlaw.zip"}]}""").build())
        list(1, zip(voiceFiles("outlaw")))
        val manager = PackManager(PackCatalog(http, server.url("/packs.json").toString()), installer(), this) {}
        manager.refresh().join()
        serve(new); list(2, new); serve(new)
        manager.install(manager.state.value.entries.single().info).join()
        assertThat(manager.state.value.entries.single().error).isNull()
        assertThat(manager.state.value.entries.single().installedVersion).isEqualTo(2)
    }

    @Test fun managerReportsAnOfflineCatalog() = runTest(UnconfinedTestDispatcher()) {
        server.enqueue(MockResponse.Builder().code(503).build())
        val manager = PackManager(PackCatalog(http, server.url("/packs.json").toString()), installer(), this) {}
        manager.refresh().join()
        assertThat(manager.state.value.catalogError).isEqualTo(PackError.NETWORK)
    }
}
