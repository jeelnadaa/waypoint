package io.github.jeelnadaa.waypoint.core.map

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Stands between the map engine and the internet, so one style works everywhere (SPEC.md §4.2):
 * - base map tiles come from a downloaded country, else from the internet;
 * - building tiles ([BUILDINGS]) come from the downloaded squares, else out of the release file, a few KB at a time;
 * - letters are kept once seen, so names can be drawn without internet.
 */
class TileServer(
    /** For pieces of files on a release. */
    private val http: OkHttpClient,
    private val letters: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val state: () -> OfflineTilesState,
) : Interceptor {
    private class Open(val files: List<File>) {
        val bytes = PartBytes(files)
        val tiles = try { PmTiles(bytes) } catch (e: IOException) { bytes.close(); throw e }
    }

    private val open = LinkedHashMap<String, Open>(16, 0.75f, true)
    private val remote = ConcurrentHashMap<String, PmTiles>()
    private val addresses = ConcurrentHashMap<String, Pair<String, Long>>()
    private val sets = ConcurrentHashMap<Pair<String, Int>, Set<List<Int>>>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host == BUILDINGS_HOST) {
            val (z, x, y) = numbers(url.encodedPath) ?: return answer(request, null, DAY)
            return answer(request, building(z, x, y), 30 * DAY)
        }
        if (LETTERS.matches(url.encodedPath)) return letters(chain)
        val (z, x, y) = (if (BASE_MAP.matches(url.encodedPath)) numbers(url.encodedPath) else null) ?: return chain.proceed(request)
        val s = state()
        if (z >= SQUARE_ZOOM) {
            val square = listOf(x shr (z - SQUARE_ZOOM), y shr (z - SQUARE_ZOOM))
            s.installedMaps.firstOrNull { square in it.ownSet }?.let { return answer(request, map(s, it).tile(z, x, y), DAY) }
        }
        return try {
            chain.proceed(request)
        } catch (e: IOException) {
            // At a border, or zoomed far out, the country's file is only part of the picture: good enough without internet.
            val tile = s.installedMaps.firstNotNullOfOrNull { map(s, it).tile(z, x, y) } ?: throw e
            answer(request, tile, 60)
        }
    }

    private val BaseMap.ownSet: Set<List<Int>> get() = sets.getOrPut(id to version) { own.toHashSet() }

    private fun map(s: OfflineTilesState, m: BaseMap): PmTiles = file(m.id, m.parts.map { s.files[it.file] ?: throw IOException("${it.file} is gone") })

    private fun file(key: String, files: List<File>): PmTiles = synchronized(open) {
        open[key]?.takeIf { it.files == files }?.let { return it.tiles }
        open.remove(key)?.bytes?.close()
        if (open.size >= MAX_OPEN) open.remove(open.keys.first())?.bytes?.close()
        Open(files).also { open[key] = it }.tiles
    }

    private fun building(z: Int, x: Int, y: Int): ByteArray? {
        if (z < SQUARE_ZOOM) return null
        val s = state()
        val key = squareKey(x shr (z - SQUARE_ZOOM), y shr (z - SQUARE_ZOOM))
        s.squaresOnPhone[key]?.let { return file("$key", listOf(it)).tile(z, x, y) }
        // Not known yet whether there are any: an error makes the map ask again, "none" would be remembered.
        if (s.buildings.isEmpty()) throw IOException("the list of buildings is not here yet")
        val square = s.squaresOnline[key] ?: return null
        val tiles = remote[square.url] ?: PmTiles { offset, length -> piece(square.url, offset, length) }.also {
            if (remote.size >= MAX_OPEN) remote.clear()
            remote[square.url] = it
        }
        return tiles.tile(z, x, y)
    }

    /** A release address forwards to a storage address that is good for a while: remembering it saves half the waiting. */
    private fun piece(url: String, offset: Long, length: Int): ByteArray {
        fun ask(from: String): Pair<ByteArray, String>? =
            http.newCall(Request.Builder().url(from).header("Range", "bytes=$offset-${offset + length - 1}").build()).execute().use { r ->
                if (r.code == 206) r.body.bytes().takeIf { it.size == length }?.let { it to r.request.url.toString() } else null
            }
        addresses[url]?.takeIf { clock() < it.second }?.let { (storage, _) -> ask(storage)?.let { return it.first } }
        val (bytes, storage) = ask(url) ?: throw IOException("no piece of $url")
        addresses[url] = storage to clock() + ADDRESS_MS
        return bytes
    }

    private fun letters(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val kept = File(letters, request.url.pathSegments.takeLast(2).joinToString("-") { it.replace(UNSAFE, "_") })
        if (kept.length() > 0) return answer(request, kept.readBytes(), 30 * DAY)
        val r = chain.proceed(request)
        if (!r.isSuccessful) return r
        val type = r.body.contentType()
        val body = r.body.bytes()
        if (body.isNotEmpty()) runCatching {
            letters.mkdirs()
            val partial = File.createTempFile("letters", null, letters)
            partial.writeBytes(body)
            partial.renameTo(kept)
        }
        return r.newBuilder().body(body.toResponseBody(type)).build()
    }

    private fun answer(request: Request, tile: ByteArray?, maxAge: Int): Response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        .code(if (tile == null) 204 else 200).message("OK").header("Cache-Control", "max-age=$maxAge")
        .body((tile ?: ByteArray(0)).toResponseBody(PROTOBUF)).build()

    companion object {
        /** Not a real address: "invalid" is reserved for that. tools/themegen writes the same one into every style. */
        const val BUILDINGS_HOST = "buildings.waypoint.invalid"
        const val BUILDINGS = "https://$BUILDINGS_HOST/{z}/{x}/{y}.pbf"
        private const val DAY = 24 * 3600
        private const val MAX_OPEN = 24
        private const val ADDRESS_MS = 4 * 60_000L
        private val PROTOBUF = "application/x-protobuf".toMediaType()
        private val BASE_MAP = Regex("/planet/[^/]+/\\d+/\\d+/\\d+\\.pbf")
        private val LETTERS = Regex("/fonts/[^/]+/\\d+-\\d+\\.pbf")
        private val NUMBERS = Regex("(\\d+)/(\\d+)/(\\d+)\\.pbf$")
        private val UNSAFE = Regex("[^A-Za-z0-9._-]")

        private fun numbers(path: String): Triple<Int, Int, Int>? = NUMBERS.find(path)?.destructured?.let { (z, x, y) -> Triple(z.toInt(), x.toInt(), y.toInt()) }

        /** What a downloaded country needs to write its names: Latin with accents and signs, Arabic (Urdu), the Indian scripts. */
        val LETTER_RANGES = listOf(0, 256, 512, 768, 1536, 2304, 2560, 2816, 3072, 3328, 7680, 8192, 8448, 8704, 9472, 9728)
        val LETTER_STYLES = listOf("Noto Sans Regular", "Noto Sans Bold", "Noto Sans Italic")
    }
}
