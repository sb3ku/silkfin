package org.jellyfin.androidtv.ui.base

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs

@Composable
internal fun LoadingShelf(height: Dp, count: Int) {
	val phase = if (SilkfinPrefs.reduceMotion(LocalContext.current)) null else {
		rememberInfiniteTransition(label = "Loading shelf").animateFloat(
			-.8f, 1.25f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "Loading artwork",
		)
	}
	Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
		repeat(count) { index ->
			Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
				.background(Color(0xFF212124)).drawWithCache {
					val gleam = listOf(Color.Transparent, Color(0x19FFF9E7), Color.Transparent)
					onDrawBehind {
						if (phase != null) {
							val x = (phase.value * count - index) * size.width
							drawRect(Brush.linearGradient(gleam, Offset(x, 0f), Offset(x + 1.3f * size.width, .35f * size.height)))
						}
					}
				})
		}
	}
	Spacer(Modifier.height(18.dp))
}
