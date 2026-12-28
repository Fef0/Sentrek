package app.sentrek.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.rasterBrightnessMax
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

/**
 * Photos as the ground of the map: aerial photos in Italy, a satellite mosaic elsewhere (see
 * [SatelliteTiles]). Steep slopes, contour lines, trails and names stay over them. Where a photo
 * is missing (no network, area downloaded without them) the drawn map shows through.
 *
 * Downloaded areas keep the same tiles in MapLibre's offline store, under the same address
 * ([OFFLINE_STYLE]): one layer for both.
 */
object MapSatellite {
    private const val SOURCE = "satellite"
    private const val LAYER = "satellite"

    /** The same address as in assets/styles/satellite.json: downloaded tiles are found by it. */
    private const val TILES = "https://${SatelliteTiles.HOST}/{z}/{x}/{y}.jpg"

    private const val TILE_SIZE = 256

    /** The style of an offline region holding only the photos (see [MapStyle.offlineUrl]). */
    const val OFFLINE_STYLE = "https://${MapStyle.BUNDLED_HOST}/styles/satellite.json"

    /** The credits the photos ask for: EOX's wording, and AGEA's name. */
    const val CREDIT =
        "EOxCloudless https://cloudless.eox.at by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2016)" +
            " · Italy: © AGEA, CC BY 4.0"

    /** Over the drawn ground, under everything else (hiking.json). */
    private const val BELOW_LAYER = "park-outline"
    private const val WATER = "water"

    /** Lakes and the sea are almost black in the photos: a light tint keeps them readable. */
    private const val WATER_OPACITY = 0.35f

    /** On the night map the photos are a little dimmer: woods and lava are dark enough already. */
    private const val NIGHT_BRIGHTNESS = 0.85f

    fun sync(style: Style, show: Boolean, night: Boolean) {
        if (show == (style.getLayer(LAYER) != null)) return
        (style.getLayer(WATER) as? FillLayer)?.setProperties(fillOpacity(if (show) WATER_OPACITY else 1f))
        if (!show) {
            style.removeLayer(LAYER)
            style.removeSource(SOURCE)
            return
        }
        val tiles = TileSet("2.2.0", TILES).apply { maxZoom = SatelliteCoverage.MAX_ZOOM.toFloat() }
        style.addSource(RasterSource(SOURCE, tiles, TILE_SIZE))
        style.addLayerBelow(
            RasterLayer(LAYER, SOURCE).withProperties(rasterBrightnessMax(if (night) NIGHT_BRIGHTNESS else 1f)),
            BELOW_LAYER,
        )
    }
}
