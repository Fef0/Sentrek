package app.sentrek.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import android.util.LruCache
import app.sentrek.geo.BoundingBox
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/**
 * How sharp the photos downloaded in Italy are; elsewhere the mosaic has a single detail worth
 * having. Each step is four times the tiles. [zoom]: the last level downloaded.
 * [metresPerPixel]: about, at Italy's latitudes.
 */
enum class SatelliteDetail(val zoom: Int, val metresPerPixel: Int) {
    Low(14, 7),
    Medium(15, 4),
    High(16, 2);

    companion object {
        fun ofZoom(zoom: Int): SatelliteDetail = entries.lastOrNull { it.zoom <= zoom } ?: Low
    }
}

/** Where the photos come from, by place and zoom level. */
object SatelliteCoverage {
    /** EOX's mosaic: the next level has four times the tiles and nothing more to see. */
    const val WORLD_MAX_ZOOM = 13

    /** AGEA's aerial photos, closer in than the mosaic is good for, up to the last level it serves. */
    const val ITALY_MIN_ZOOM = 12
    const val MAX_ZOOM = 18

    /** Italy, roughly: a tile outside isn't asked of AGEA. */
    private val ITALY = listOf(
        BoundingBox(south = 43.7, west = 6.6, north = 47.1, east = 13.95),
        BoundingBox(south = 40.7, west = 9.7, north = 44.5, east = 14.6),
        BoundingBox(south = 37.9, west = 13.4, north = 42.3, east = 18.6),
        BoundingBox(south = 35.4, west = 11.8, north = 38.9, east = 15.8),
        BoundingBox(south = 38.8, west = 8.0, north = 41.4, east = 9.9),
    )

    fun inItaly(box: BoundingBox): Boolean = ITALY.any { it.intersects(box) }

    /** The last level to download for [box] at [detail]. */
    fun offlineZoom(box: BoundingBox, detail: SatelliteDetail): Int = if (inItaly(box)) detail.zoom else WORLD_MAX_ZOOM

    internal fun box(z: Int, x: Int, y: Int): BoundingBox {
        val n = 1 shl z
        fun lat(row: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2.0 * row / n))))
        return BoundingBox(south = lat(y + 1), west = x * 360.0 / n - 180, north = lat(y), east = (x + 1) * 360.0 / n - 180)
    }
}

/**
 * Answers MapLibre's requests for `https://[HOST]/{z}/{x}/{y}.jpg` with the best free photo of
 * that spot, so the map and the offline downloads see one source:
 *
 * - in Italy, close in, AGEA's aerial photos (CC BY 4.0): one flight each year over a third of
 *   the regions, so the three are tried in turn;
 * - everywhere else, and further out, EOX's Sentinel-2 mosaic of 2016 (CC BY 4.0).
 *
 * Tiles across a border are put together from what each has. Where there is nothing sharper than
 * the mosaic, the answer is "no content" and MapLibre keeps the coarser tile. With a server of
 * the user's own ([Server.Satellite]) every tile comes from there.
 */
internal object SatelliteTiles : Interceptor {
    const val HOST = "satellite.sentrek.invalid"

    private const val EOX = "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g"
    private const val AGEA = "https://geoportale.agea.gov.it/image/rest/services/AgEA"
    private val FLIGHTS = listOf(2022, 2023, 2024)
    private const val TILE_SIZE = 256

    /** AGEA's empty tiles are PNGs of under 900 bytes. */
    private const val EMPTY_BYTES = 1_000

    /** The photos don't change: a year. */
    private const val KEEP_S = 365 * 86_400

    /** The flight that covers the surroundings (level 9 tile), tried first. */
    private const val HINT_ZOOM = 9
    private val flightHint = ConcurrentHashMap<Triple<Int, Int, Int>, Int>()

    /** Level [SatelliteCoverage.ITALY_MIN_ZOOM] tiles without aerial photos: nothing closer in either. */
    private val empty: MutableSet<Triple<Int, Int, Int>> = ConcurrentHashMap.newKeySet()

    /** Mosaic tiles to fill the borders with: neighbours need the same one. */
    private val mosaic = LruCache<Triple<Int, Int, Int>, ByteArray>(8)

    /** A server that didn't give the photo, though it should have it: asked again later. */
    private class ServerError(val code: Int) : IOException("HTTP $code")

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != HOST) return chain.proceed(request)
        val answer = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        return try {
            val (z, x, y) = request.url.pathSegments.map { it.removeSuffix(".jpg").toInt() }
            val photo = photo(chain, z, x, y)
            answer.code(if (photo != null) 200 else 204)
                .message(if (photo != null) "OK" else "No Content")
                .header("Cache-Control", "max-age=$KEEP_S")
                .body((photo ?: ByteArray(0)).toResponseBody("image/jpeg".toMediaType()))
                .build()
        } catch (e: ServerError) {
            Log.w("SatelliteTiles", "${request.url.encodedPath}: ${e.message}")
            answer.code(503).message("Unavailable").body(ByteArray(0).toResponseBody(null)).build()
        }
    }

    private fun photo(chain: Interceptor.Chain, z: Int, x: Int, y: Int): ByteArray? {
        ServerRoutes.customFor(Server.Satellite)?.let { return fetch(chain, customUrl(it, z, x, y)) }
        if (z < SatelliteCoverage.ITALY_MIN_ZOOM || !SatelliteCoverage.inItaly(SatelliteCoverage.box(z, x, y))) {
            return if (z <= SatelliteCoverage.WORLD_MAX_ZOOM) mosaic(chain, z, x, y) else null
        }

        val first = above(z, x, y, SatelliteCoverage.ITALY_MIN_ZOOM)
        val pieces = ArrayList<ByteArray>()
        if (first !in empty) {
            val hintKey = above(z, x, y, HINT_ZOOM)
            val hint = flightHint[hintKey]
            for (year in FLIGHTS.sortedByDescending { it == hint }) {
                val tile = fetch(chain, "$AGEA/Ortofoto_AgEA_$year/ImageServer/WMTS/tile/1.0.0/AgEA_Ortofoto_AgEA_$year/default/GoogleMapsCompatible/$z/$y/$x")
                    ?: continue
                if (isJpeg(tile)) {
                    // No transparency: this flight has all of it.
                    flightHint[hintKey] = year
                    return tile
                }
                if (tile.size > EMPTY_BYTES) pieces += tile
            }
            if (pieces.isEmpty() && z == first.first) empty += first
        }
        if (pieces.isEmpty()) return if (z <= SatelliteCoverage.WORLD_MAX_ZOOM) mosaic(chain, z, x, y) else null
        return combine(chain, z, x, y, pieces)
    }

    /** The [pieces] (transparent where they have nothing) over the mosaic. */
    private fun combine(chain: Interceptor.Chain, z: Int, x: Int, y: Int, pieces: List<ByteArray>): ByteArray {
        val out = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val whole = Rect(0, 0, TILE_SIZE, TILE_SIZE)
        val base = above(z, x, y, minOf(z, SatelliteCoverage.WORLD_MAX_ZOOM))
        mosaic(chain, base.first, base.second, base.third)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let {
            val levels = z - base.first
            val side = TILE_SIZE shr levels
            val left = (x - (base.second shl levels)) * side
            val top = (y - (base.third shl levels)) * side
            canvas.drawBitmap(it, Rect(left, top, left + side, top + side), whole, smooth)
            it.recycle()
        }
        for (piece in pieces) {
            val bitmap = BitmapFactory.decodeByteArray(piece, 0, piece.size) ?: continue
            canvas.drawBitmap(bitmap, null, whole, smooth)
            bitmap.recycle()
        }
        return ByteArrayOutputStream().use {
            out.compress(Bitmap.CompressFormat.JPEG, 85, it)
            out.recycle()
            it.toByteArray()
        }
    }

    /** A tile on the user's [server]: its address with the numbers filled in, or in the mosaic's order after it. */
    internal fun customUrl(server: String, z: Int, x: Int, y: Int): String =
        if ("{z}" in server) MapTiles.url(server, z, x, y) else "${server.trimEnd('/')}/$z/$y/$x.jpg"

    private fun mosaic(chain: Interceptor.Chain, z: Int, x: Int, y: Int): ByteArray? {
        val key = Triple(z, x, y)
        mosaic.get(key)?.let { return it }
        return fetch(chain, "$EOX/$z/$y/$x.jpg")?.also { mosaic.put(key, it) }
    }

    /** The tile over [z]/[x]/[y] at level [level]. */
    private fun above(z: Int, x: Int, y: Int, level: Int) = Triple(level, x shr (z - level), y shr (z - level))

    /** The file at [url]; null where the server has none (AGEA answers 400 outside its regions). */
    private fun fetch(chain: Interceptor.Chain, url: String): ByteArray? =
        chain.proceed(chain.request().newBuilder().url(url).build()).use { response ->
            when (response.code) {
                200 -> response.body!!.bytes()
                204, 400, 404 -> null
                else -> throw ServerError(response.code)
            }
        }

    private fun isJpeg(bytes: ByteArray) = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
}
