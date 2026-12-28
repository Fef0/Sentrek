package app.sentrek.map

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

/**
 * The map's vector tiles under one address that never changes.
 *
 * OpenFreeMap names its tiles after the version of the map (".../planet/20261220_080001_pt/..."),
 * a new one about every week, and MapLibre stores each tile under the address it came from. Left
 * so, downloaded areas couldn't be found offline any more once the app had heard of a newer
 * version. So MapLibre is told of [ADDRESS] only, and requests go to the current version here.
 */
object MapTiles : Interceptor {
    /** The map's description (TileJSON), which says where its tiles are. */
    const val DESCRIPTION = "https://tiles.openfreemap.org/planet"

    /** As long as the versions' names: tiles stored under those move here faster ([MapStore]). */
    private const val PREFIX = "$DESCRIPTION/always_the_current/"

    /** The address every tile is asked for and stored under. */
    const val ADDRESS = "$PREFIX{z}/{x}/{y}.pbf"

    /** The address no longer tells the version: a tile seen online after this long is checked again. */
    const val KEEP_S = 30 * 86_400L

    private const val RECHECK_MS = 10 * 60_000L

    /** Where the tiles are now, according to [server] (the user's own may be set meanwhile). */
    private class Current(val server: String, val address: String, val at: Long)

    @Volatile
    private var current: Current? = null
    private val lock = Any()

    /** Asks the server where the map's tiles are now: the address names the version. Null when it can't be told. */
    fun currentAddress(): String? = runCatching {
        MapEngine.httpClient.newCall(Request.Builder().url(DESCRIPTION).build()).execute().use { response ->
            if (response.isSuccessful) current?.address else null
        }
    }.getOrNull()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        return when {
            url == DESCRIPTION -> description(chain)
            url.startsWith(PREFIX) -> tile(chain, url.removePrefix(PREFIX).substringBefore('.').split('/'))
            else -> chain.proceed(request)
        }
    }

    private fun description(chain: Interceptor.Chain): Response {
        val server = ServerRoutes.rewrite(DESCRIPTION)
        // Always whole: "not modified" wouldn't say where the tiles are.
        val request = chain.request().newBuilder().removeHeader("If-None-Match").removeHeader("If-Modified-Since").build()
        val response = chain.proceed(request)
        if (response.code != 200) return response
        val text = response.body!!.string()
        val address = addressIn(text) ?: throw IOException("No tile address in the map's description")
        current = Current(server, address, System.currentTimeMillis())
        return response.newBuilder().body(withFixedAddress(text).toResponseBody("application/json".toMediaType())).build()
    }

    private fun tile(chain: Interceptor.Chain, zxy: List<String>): Response {
        fun ask(address: String) = chain.proceed(chain.request().newBuilder().url(fill(address, zxy)).build())
        val known = known(chain)
        var response = ask(known.address)
        // Versions may be taken down after a while.
        if (response.code == 404 && System.currentTimeMillis() - known.at > RECHECK_MS) {
            val newer = known(chain, after = known)
            if (newer.address != known.address) {
                response.close()
                response = ask(newer.address)
            }
        }
        return response.newBuilder()
            .request(chain.request())
            .header("Cache-Control", "max-age=$KEEP_S")
            .removeHeader("Expires")
            .build()
    }

    /** Where the tiles are, asked once for all the tiles waiting for it; asked again if it's still [after]. */
    private fun known(chain: Interceptor.Chain, after: Current? = null): Current {
        val server = ServerRoutes.rewrite(DESCRIPTION)
        fun usable() = current?.takeIf { it.server == server && it !== after }
        usable()?.let { return it }
        synchronized(lock) {
            usable()?.let { return it }
            chain.proceed(Request.Builder().url(DESCRIPTION).build()).use { response ->
                if (!response.isSuccessful) throw IOException("The map's description: HTTP ${response.code}")
                val address = addressIn(response.body!!.string()) ?: throw IOException("No tile address in the map's description")
                return Current(server, address, System.currentTimeMillis()).also { current = it }
            }
        }
    }

    private val TILES = Regex("\"tiles\"\\s*:\\s*\\[\\s*\"([^\"]+)\"[^\\]]*\\]")

    /** The tile address in a TileJSON. */
    internal fun addressIn(description: String): String? =
        TILES.find(description)?.groupValues?.get(1)?.replace("\\/", "/")

    /** The TileJSON [description] with [ADDRESS] in place of its own. */
    internal fun withFixedAddress(description: String): String =
        TILES.replace(description) { "\"tiles\":[\"$ADDRESS\"]" }

    /** The address of one tile: [zxy] in place of {z}, {x} and {y}. */
    private fun fill(address: String, zxy: List<String>): String =
        address.replace("{z}", zxy[0]).replace("{x}", zxy[1]).replace("{y}", zxy[2])

    fun url(address: String, z: Int, x: Int, y: Int): String = fill(address, listOf("$z", "$x", "$y"))
}
