package app.sentrek.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.sentrek.R
import app.sentrek.ui.Format
import app.sentrek.ui.TouchTarget

/** A height above sea level and where it comes from. */
data class Altitude(val metres: Double, val source: Source) {
    enum class Source { Barometer, Map, Gps }
}

/**
 * The height where the user is, small, as wide as a map button: the number, and under it
 * where it comes from.
 */
@Composable
fun Altimeter(altitude: Altitude, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = colors.surface.copy(alpha = 0.92f),
        contentColor = colors.onSurface,
        shadowElevation = 4.dp,
    ) {
        Column(
            Modifier.widthIn(min = TouchTarget).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(Format.elevation(altitude.metres), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                stringResource(
                    when (altitude.source) {
                        Altitude.Source.Barometer -> R.string.altimeter_barometer
                        Altitude.Source.Map -> R.string.altimeter_map
                        Altitude.Source.Gps -> R.string.altimeter_gps
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
