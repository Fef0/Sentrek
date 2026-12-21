package app.sentrek.home

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.sentrek.R
import app.sentrek.ui.Format

/** A height above sea level and where it comes from. */
data class Altitude(val metres: Double, val source: Source) {
    enum class Source { Barometer, Map, Gps }
}

/**
 * The height where the user is, as small as the scale bar beside it and drawn the same way:
 * straight on the map, with a halo. The number, then where it comes from.
 */
@Composable
fun Altimeter(altitude: Altitude, modifier: Modifier = Modifier, night: Boolean = false) {
    val ink = if (night) Color.White else Color.Black
    val halo = if (night) Color.Black else Color.White
    val source = stringResource(
        when (altitude.source) {
            Altitude.Source.Barometer -> R.string.altimeter_barometer
            Altitude.Source.Map -> R.string.altimeter_map
            Altitude.Source.Gps -> R.string.altimeter_gps
        },
    )
    Text(
        "▲ " + Format.elevation(altitude.metres) + " · " + source,
        modifier = modifier,
        maxLines = 1,
        style = TextStyle(
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ink,
            shadow = Shadow(halo, Offset.Zero, blurRadius = 6f),
        ),
    )
}
