package app.sentrek.map

import app.sentrek.geo.LatLon
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.rgb
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * The spot under the finger on an elevation profile: a dark dot with a white ring, as the
 * dot on the profile itself, over the lines and points.
 */
object ProfileCursorLayer {
    private const val ID = "profile-cursor"

    /** [at]: the spot; null: nothing shown. */
    fun sync(style: Style, at: LatLon?) {
        val features = listOfNotNull(at?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })
        val collection = FeatureCollection.fromFeatures(features)
        val source = style.getSourceAs<GeoJsonSource>(ID)
        if (source != null) {
            source.setGeoJson(collection)
            return
        }
        style.addSource(GeoJsonSource(ID, collection))
        MapOrder.addSignal(
            style,
            CircleLayer(ID, ID).withProperties(
                circleRadius(8f),
                circleColor(rgb(33, 33, 33)),
                circleStrokeColor(rgb(255, 255, 255)),
                circleStrokeWidth(3f),
            ),
        )
    }
}
