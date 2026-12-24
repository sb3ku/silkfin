package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

internal val LocalCinemaNotice = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
internal fun BoxScope.CinemaNotice(message: String?, clear: () -> Unit) {
	LaunchedEffect(message) {
		if (message != null) {
			delay(2500)
			clear()
		}
	}
	var last by remember { mutableStateOf("") }
	LaunchedEffect(message) { if (message != null) last = message }
	AnimatedVisibility(
		visible = message != null, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp),
		enter = fadeIn(tween(190)) + slideInVertically(tween(215)) { it / 3 },
		exit = fadeOut(tween(180)),
	) {
		Row(Modifier.widthIn(max = 410.dp).background(Color(0xF11C1D22), CircleShape)
			.border(.6.dp, Color(0x34FFFFFF), CircleShape).padding(horizontal = 16.dp, vertical = 10.dp)
			.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			Icon(painterResource(R.drawable.wave_info), null, Modifier.size(15.dp), tint = CinemaIvory)
			Text(message ?: last, color = CinemaIvory, fontSize = 13.sp, maxLines = 2)
		}
	}
}
