package app.sentrek.map

import app.sentrek.geo.LatLon
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.rgb
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * A stretch of a track picked from its list of paths: wide and bright over the track, so it
 * stands out whatever the track's colour.
 */
object StretchLayer {
    private const val ID = "stretch"

    /** [points]: the stretch; fewer than two: nothing shown. */
    fun sync(style: Style, points: List<LatLon>) {
        val features = if (points.size >= 2) {
            listOf(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })))
        } else {
            emptyList()
        }
        val collection = FeatureCollection.fromFeatures(features)
        val source = style.getSourceAs<GeoJsonSource>(ID)
        if (source != null) {
            source.setGeoJson(collection)
            return
        }
        style.addSource(GeoJsonSource(ID, collection))
        MapOrder.addLine(
            style,
            LineLayer("$ID-casing", ID).withProperties(
                lineColor(rgb(33, 33, 33)),
                lineWidth(13f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        MapOrder.addLine(
            style,
            LineLayer(ID, ID).withProperties(
                lineColor(rgb(255, 214, 0)),
                lineWidth(8f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
    }
}
