package app.sentrek.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.util.Log
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * MapLibre's database of downloaded and cached tiles.
 *
 * It must never be written while MapLibre has it open: the app and MapLibre each have their own
 * SQLite, and two in one process don't see each other's locks. Hence [moveToFixedAddress] runs
 * before any map (see [MapEngine.ready]), and updates go through MapLibre's own merge.
 */
object MapStore {
    private const val TAG = "MapStore"
    private const val NAME = "mbgl-offline.db"
    private const val DONE = "map-tiles-fixed-address"
    private const val BATCH = 500

    fun file(context: Context) = File(context.filesDir, NAME)

    /** Opens a database in MapLibre's journal mode: Android's own default may be another, and would stay. */
    fun open(file: File, flags: Int): SQLiteDatabase =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SQLiteDatabase.openDatabase(
                file,
                SQLiteDatabase.OpenParams.Builder()
                    .setOpenFlags(flags)
                    .setJournalMode("DELETE")
                    // Not Android's default, which deletes a database it can't read.
                    .setErrorHandler { Log.e(TAG, "Unreadable: ${it.path}") }
                    .build(),
            )
        } else {
            SQLiteDatabase.openDatabase(file.path, null, flags) { Log.e(TAG, "Unreadable: ${it.path}") }
        }

    fun needsMove(context: Context): Boolean {
        val done = File(context.filesDir, DONE)
        if (done.exists()) return false
        if (file(context).exists()) return true
        runCatching { done.writeText("") } // Nothing stored yet.
        return false
    }

    /**
     * Once, for maps downloaded before [MapTiles]: their tiles move from the address of their
     * version to the fixed one. Where the same tile is there in several versions, the newest
     * stays. Also undone: the marks left by former updates, which kept MapLibre from showing
     * tiles without asking the server first. Interrupted, it carries on at the next start.
     */
    fun moveToFixedAddress(context: Context) {
        val start = System.currentTimeMillis()
        runCatching {
            open(file(context), SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.rawQuery("PRAGMA busy_timeout = 30000", null).use { it.moveToFirst() }
                // Kept until it's all done: the description no longer tells once it's changed.
                val beforeFile = File(context.filesDir, "$DONE.from")
                if (!beforeFile.exists()) beforeFile.writeText(description(db)?.let(MapTiles::addressIn).orEmpty())
                val before = beforeFile.readText()
                descriptionToFixed(db)
                val old = addresses(db)
                    .filter { it != MapTiles.ADDRESS && (it == before || it.startsWith(MapTiles.DESCRIPTION + "/")) }
                    .sortedDescending() // Newest version first: it's the one kept.
                var moved = 0
                for (address in old) {
                    do {
                        val count = move(db, address)
                        moved += count
                    } while (count > 0)
                }
                db.execSQL(
                    "UPDATE resources SET must_revalidate = 0 " +
                        "WHERE must_revalidate != 0 AND id IN (SELECT resource_id FROM region_resources)",
                )
                db.execSQL(
                    "UPDATE tiles SET must_revalidate = 0 " +
                        "WHERE must_revalidate != 0 AND id IN (SELECT tile_id FROM region_tiles)",
                )
                Log.i(TAG, "$moved tiles of ${old.size} versions moved in ${System.currentTimeMillis() - start} ms")
            }
            File(context.filesDir, DONE).writeText("")
            File(context.filesDir, "$DONE.from").delete()
        }.onFailure { Log.e(TAG, "Tiles not moved", it) }
    }

    private fun description(db: SQLiteDatabase): String? =
        db.rawQuery("SELECT data, compressed FROM resources WHERE url = ?", arrayOf(MapTiles.DESCRIPTION)).use { c ->
            if (c.moveToFirst()) unpack(c.getBlob(0), c.getInt(1) != 0)?.decodeToString() else null
        }

    /** The stored description of the map names the fixed address. */
    private fun descriptionToFixed(db: SQLiteDatabase) {
        val text = description(db) ?: return
        db.execSQL(
            "UPDATE resources SET data = ?, compressed = 0, etag = NULL, expires = 0, must_revalidate = 0 WHERE url = ?",
            arrayOf<Any>(MapTiles.withFixedAddress(text).encodeToByteArray(), MapTiles.DESCRIPTION),
        )
    }

    /** Moves up to [BATCH] tiles from [address]; returns how many there were. */
    private fun move(db: SQLiteDatabase, address: String): Int {
        val tiles = ArrayList<LongArray>()
        db.rawQuery("SELECT id, pixel_ratio, z, x, y FROM tiles WHERE url_template = ? LIMIT $BATCH", arrayOf(address)).use { c ->
            while (c.moveToNext()) tiles += LongArray(5) { c.getLong(it) }
        }
        db.beginTransaction()
        try {
            for ((id, ratio, z, x, y) in tiles) {
                val kept = db.rawQuery(
                    "SELECT id FROM tiles WHERE url_template = ? AND pixel_ratio = ? AND z = ? AND x = ? AND y = ?",
                    arrayOf(MapTiles.ADDRESS, "$ratio", "$z", "$x", "$y"),
                ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                if (kept == null) {
                    db.execSQL("UPDATE tiles SET url_template = ?, must_revalidate = 0 WHERE id = ?", arrayOf<Any>(MapTiles.ADDRESS, id))
                } else {
                    db.execSQL(
                        "INSERT OR IGNORE INTO region_tiles (region_id, tile_id) SELECT region_id, ? FROM region_tiles WHERE tile_id = ?",
                        arrayOf<Any>(kept, id),
                    )
                    db.execSQL("DELETE FROM region_tiles WHERE tile_id = ?", arrayOf<Any>(id))
                    db.execSQL("DELETE FROM tiles WHERE id = ?", arrayOf<Any>(id))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return tiles.size
    }

    /** Every tile address in the database, one look-up each through the table's index. */
    private fun addresses(db: SQLiteDatabase): List<String> {
        val found = mutableListOf<String>()
        while (true) {
            found += db.rawQuery("SELECT MIN(url_template) FROM tiles WHERE url_template > ?", arrayOf(found.lastOrNull() ?: ""))
                .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null } ?: return found
        }
    }

    private fun unpack(data: ByteArray?, compressed: Boolean): ByteArray? {
        data ?: return null
        val raw = if (compressed) InflaterInputStream(data.inputStream()).use { it.readBytes() } else data
        val gzipped = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        return if (gzipped) GZIPInputStream(raw.inputStream()).use { it.readBytes() } else raw
    }
}
