package app.sentrek.maps

import android.content.ContentValues
import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import app.sentrek.geo.RegionCell
import app.sentrek.map.MapEngine
import app.sentrek.map.MapStore
import app.sentrek.map.MapTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.DeflaterOutputStream

/**
 * Today's map for an area already downloaded, prepared in a file of its own: MapLibre merges it
 * in one go once it's all there ([RegionRepository]), so the map the area has stays whole and
 * usable until then. A tile that didn't change costs a "not modified". Closed midway, it carries
 * on from the file.
 */
internal class AreaUpdate(private val context: Context, private val connectivity: Connectivity) {
    /** What is in [file] for MapLibre to merge; [changed] tiles, maybe none. */
    class Prepared(val file: File, val changed: Int)

    private class Tile(val z: Int, val x: Int, val y: Int, val etag: String?, val modified: Long)

    private class Region(val definition: String, val description: ByteArray)

    private class Fresh(val data: ByteArray, val etag: String?, val modified: Long)

    private val dir = File(context.filesDir, "map-updates")

    fun discard(cell: RegionCell) {
        dir.listFiles { f -> f.name.startsWith(cell.id + ".") }?.forEach { it.delete() }
    }

    /**
     * Fetches what changed in the region [regionId] of [cell], from the map version at [address].
     * Waits out a lost connection; throws when the server keeps failing.
     */
    suspend fun prepare(cell: RegionCell, regionId: Long, address: String, onProgress: suspend (Float, Long) -> Unit): Prepared =
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val file = File(dir, "${cell.id}.${address.hashCode()}.db")
            // Begun with another version of the map: no use now.
            dir.listFiles { f -> f.name.startsWith(cell.id + ".") && !f.name.startsWith(file.name) }?.forEach { it.delete() }
            val (region, tiles) = stored(regionId)
            MapStore.open(file, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY).use { db ->
                createSchema(db, region)
                val done = HashSet<Triple<Int, Int, Int>>()
                db.rawQuery("SELECT z, x, y FROM done", null).use { c ->
                    while (c.moveToNext()) done += Triple(c.getInt(0), c.getInt(1), c.getInt(2))
                }
                val left = tiles.filter { Triple(it.z, it.x, it.y) !in done }
                val next = AtomicInteger()
                val lock = Mutex()
                var completed = tiles.size - left.size
                var bytes = 0L
                coroutineScope {
                    repeat(WORKERS) {
                        launch {
                            while (true) {
                                val tile = left.getOrNull(next.getAndIncrement()) ?: break
                                val fresh = fetch(tile, address)
                                lock.withLock {
                                    save(db, tile, fresh)
                                    bytes += fresh?.data?.size ?: 0
                                    completed++
                                    onProgress(completed.toFloat() / tiles.size, bytes)
                                }
                            }
                        }
                    }
                }
                val changed = db.rawQuery("SELECT COUNT(*) FROM tiles", null).use { c ->
                    c.moveToFirst()
                    c.getInt(0)
                }
                Prepared(file, changed)
            }
        }

    /** The area as MapLibre has it: its region, and the map's tiles in it. */
    private suspend fun stored(regionId: Long): Pair<Region, List<Tile>> {
        var tries = 0
        while (true) {
            try {
                return MapStore.open(MapStore.file(context), SQLiteDatabase.OPEN_READONLY).use { read(it, regionId) }
            } catch (e: SQLException) {
                // MapLibre was writing.
                if (++tries == TRIES) throw IOException(e)
                delay(RETRY_MS)
            }
        }
    }

    private fun read(db: SQLiteDatabase, regionId: Long): Pair<Region, List<Tile>> {
        val region = db.rawQuery("SELECT definition, description FROM regions WHERE id = ?", arrayOf("$regionId")).use { c ->
            if (!c.moveToFirst()) throw IOException("Region $regionId is gone")
            Region(c.getString(0), c.getBlob(1))
        }
        val tiles = ArrayList<Tile>()
        db.rawQuery(
            "SELECT t.z, t.x, t.y, t.etag, t.modified FROM region_tiles r JOIN tiles t ON t.id = r.tile_id " +
                "WHERE r.region_id = ? AND t.url_template = ?",
            arrayOf("$regionId", MapTiles.ADDRESS),
        ).use { c ->
            while (c.moveToNext()) tiles += Tile(c.getInt(0), c.getInt(1), c.getInt(2), c.getString(3), c.getLong(4))
        }
        if (tiles.isEmpty()) throw IOException("Region $regionId has no tiles")
        return region to tiles
    }

    /** The tile as it is now; null when it's the one the area has. */
    private suspend fun fetch(tile: Tile, address: String): Fresh? {
        var failures = 0
        while (true) {
            try {
                return runInterruptible { ask(tile, address) }
            } catch (e: IOException) {
                if (!connectivity.online.value) {
                    connectivity.online.first { it }
                } else {
                    if (++failures == TRIES) throw e
                    delay(RETRY_MS * failures)
                }
            }
        }
    }

    private fun ask(tile: Tile, address: String): Fresh? {
        val request = Request.Builder().url(MapTiles.url(address, tile.z, tile.x, tile.y))
        tile.etag?.let { request.header("If-None-Match", it) }
        return MapEngine.httpClient.newCall(request.build()).execute().use { response ->
            when (response.code) {
                200 -> Fresh(
                    response.body!!.bytes(),
                    response.header("ETag"),
                    // MapLibre merges only what is newer than what it has.
                    maxOf((response.headers.getDate("Last-Modified")?.time ?: 0L) / 1000, tile.modified + 1),
                )
                // Nothing there now: the area keeps what it has.
                304, 204, 404 -> null
                else -> throw IOException("HTTP ${response.code}")
            }
        }
    }

    private fun save(db: SQLiteDatabase, tile: Tile, fresh: Fresh?) {
        db.beginTransaction()
        try {
            if (fresh != null) {
                val now = System.currentTimeMillis() / 1000
                val packed = ByteArrayOutputStream()
                DeflaterOutputStream(packed).use { it.write(fresh.data) }
                val compressed = packed.size() < fresh.data.size
                val id = db.insertOrThrow(
                    "tiles",
                    null,
                    ContentValues().apply {
                        put("url_template", MapTiles.ADDRESS)
                        put("pixel_ratio", 1)
                        put("z", tile.z)
                        put("x", tile.x)
                        put("y", tile.y)
                        put("expires", now + MapTiles.KEEP_S)
                        put("modified", fresh.modified)
                        put("etag", fresh.etag)
                        put("data", if (compressed) packed.toByteArray() else fresh.data)
                        put("compressed", if (compressed) 1 else 0)
                        put("accessed", now)
                        put("must_revalidate", 0)
                    },
                )
                db.execSQL("INSERT INTO region_tiles (region_id, tile_id) VALUES (1, ?)", arrayOf<Any>(id))
            }
            db.execSQL("INSERT INTO done (z, x, y) VALUES (?, ?, ?)", arrayOf<Any>(tile.z, tile.x, tile.y))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** MapLibre's own tables (its schema 6), as its merge expects them, and the tiles already seen to. */
    private fun createSchema(db: SQLiteDatabase, region: Region) {
        if (db.version == SCHEMA) return
        db.beginTransaction()
        try {
            db.execSQL(
                "CREATE TABLE resources (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, kind INTEGER NOT NULL, " +
                    "expires INTEGER, modified INTEGER, etag TEXT, data BLOB, compressed INTEGER NOT NULL DEFAULT 0, " +
                    "accessed INTEGER NOT NULL, must_revalidate INTEGER NOT NULL DEFAULT 0, UNIQUE (url))",
            )
            db.execSQL(
                "CREATE TABLE tiles (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, url_template TEXT NOT NULL, " +
                    "pixel_ratio INTEGER NOT NULL, z INTEGER NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, expires INTEGER, " +
                    "modified INTEGER, etag TEXT, data BLOB, compressed INTEGER NOT NULL DEFAULT 0, accessed INTEGER NOT NULL, " +
                    "must_revalidate INTEGER NOT NULL DEFAULT 0, UNIQUE (url_template, pixel_ratio, z, x, y))",
            )
            db.execSQL("CREATE TABLE regions (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, definition TEXT NOT NULL, description BLOB)")
            db.execSQL("CREATE TABLE region_resources (region_id INTEGER NOT NULL, resource_id INTEGER NOT NULL, UNIQUE (region_id, resource_id))")
            db.execSQL("CREATE TABLE region_tiles (region_id INTEGER NOT NULL, tile_id INTEGER NOT NULL, UNIQUE (region_id, tile_id))")
            db.execSQL("CREATE TABLE done (z INTEGER NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL)")
            db.execSQL("INSERT INTO regions (id, definition, description) VALUES (1, ?, ?)", arrayOf<Any>(region.definition, region.description))
            db.version = SCHEMA
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private companion object {
        /** MapLibre's database version; it refuses to merge another. */
        const val SCHEMA = 6

        /** OpenFreeMap allows 4 requests at once, the map on screen included. */
        const val WORKERS = 3
        const val TRIES = 6
        const val RETRY_MS = 3_000L
    }
}
