package org.jellyfin.androidtv.ui.base

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun LoadingShelf(height: Dp, count: Int) {
	val animation = rememberInfiniteTransition(label = "Loading shelf")
	val pulse = animation.animateFloat(.35f, .8f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "Loading artwork")
	Row(Modifier.fillMaxWidth().height(height).graphicsLayer { alpha = pulse.value }, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
		repeat(count) {
			Box(Modifier.weight(1f).fillMaxHeight().background(Brush.linearGradient(
				listOf(Color(0xFF373840), Color(0xFF1F2026))), RoundedCornerShape(10.dp)))
		}
	}
	Spacer(Modifier.height(18.dp))
}
