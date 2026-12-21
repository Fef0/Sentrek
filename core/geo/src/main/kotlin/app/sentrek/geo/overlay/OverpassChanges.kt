package app.sentrek.geo.overlay

import app.sentrek.geo.BoundingBox
import com.google.gson.JsonParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Has anything an area's details are made of changed on OpenStreetMap since a date? One
 * small question to Overpass ("out count"), instead of downloading them all again.
 *
 * It counts what was added or edited since then: the ways, the points they're drawn through
 * (a path moved), the places, the routes. Deleted things aren't counted: they're simply gone
 * from the data, so a full download now and then still catches those.
 */
object OverpassChanges {
    fun query(kind: MapKind, box: BoundingBox, sinceMs: Long): String {
        val bbox = "${box.south},${box.west},${box.north},${box.east}"
        val since = "(newer:\"${iso(sinceMs)}\")"
        val head = "[out:json][timeout:90][bbox:$bbox];"
        return head + when (kind) {
            MapKind.Hiking ->
                "(${OverpassOverlay.TRAILS})->.t;(${OverpassOverlay.POIS})->.p;${OverpassOverlay.ROUTES}->.r;" +
                    "(way.t$since;node(w.t)$since;nwr.p$since;rel.r$since;way(r.r)($bbox)$since;);"
            MapKind.Winter ->
                "rel[\"route\"=\"piste\"]->.r;(way[\"piste:type\"];way(r.r)($bbox);)->.w;" +
                    "(rel.r$since;way.w$since;node(w.w)$since;);"
            MapKind.Cycling ->
                "rel[\"route\"~\"^(bicycle|mtb)$\"]->.r;way(r.r)($bbox)->.w;" +
                    "(rel.r$since;way.w$since;node(w.w)$since;);"
        } + "out count;"
    }

    /** The number of changes in Overpass's answer to [query]; null when it isn't one. */
    fun count(answer: String): Long? = runCatching {
        val elements = JsonParser.parseString(answer).asJsonObject.getAsJsonArray("elements")
        elements.sumOf { e ->
            e.asJsonObject.getAsJsonObject("tags")?.get("total")?.asString?.toLongOrNull() ?: 0L
        }.takeIf { elements.size() > 0 }
    }.getOrNull()

    private fun iso(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
}
