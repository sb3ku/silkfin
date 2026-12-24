package org.jellyfin.androidtv.ui.settings.screen.customization.subtitle.composable

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.playback.CHAPTER_INSET_DP
import org.jellyfin.androidtv.ui.playback.CONTROLS_INSET_DP
import org.jellyfin.androidtv.ui.playback.subtitleOffset
import org.koin.compose.koinInject

/** Sample text cues use the player's font, styling and clearance on a full 16:9 canvas. */
@Composable
internal fun SubtitleFramePreview(visible: Boolean, preferences: UserPreferences, offset: Float, onDismiss: () -> Unit) {
	DialogBase(visible = visible, onDismissRequest = onDismiss, scrimColor = Color.Black) {
		var mode by remember { mutableIntStateOf(0) }
		val stage = when (mode) {
			1 -> R.string.btr_preview_controls
			2 -> R.string.lbl_chapters
			else -> R.string.btr_preview_scene
		}
		val inset = when (mode) {
			1 -> CONTROLS_INSET_DP
			2 -> CHAPTER_INSET_DP
			else -> 0
		}
		BoxWithConstraints(Modifier.fillMaxSize().clickable { mode = (mode + 1) % 3 }) {
			val background = koinInject<BackgroundService>()
			val still by background.currentBackground.collectAsState()
			val enabled by background.enabled.collectAsState()
			val picture = still?.takeIf { enabled }
			if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			else Image(painterResource(R.drawable.moviebg), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
				0f to Color(0xbb080808), .34f to Color.Transparent, 1f to Color(0xee080808),
			)))
			Box(Modifier.fillMaxSize().overscan().border(1.dp, Color(0x55ffffff))) {
				Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
					Text(stringResource(stage), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CinemaIvory)
					Text(stringResource(R.string.btr_preview_switch), color = CinemaIvory, fontSize = 12.sp)
				}
				if (mode > 0) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp)) {
					if (mode == 2) {
						Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
							listOf("00:00", "04:22", "09:13", "15:31", "20:04").forEachIndexed { index, time ->
								val shape = RoundedCornerShape(7.dp)
								Box(Modifier.weight(1f).height(84.dp).clip(shape).background(Color(0xff28282b))
									.then(if (index == 2) Modifier.border(2.dp, CinemaIvory, shape) else Modifier)) {
									if (picture != null) Image(picture, null, Modifier.fillMaxSize(), alpha = .5f,
										contentScale = ContentScale.Crop)
									Text(time, Modifier.align(Alignment.BottomStart).padding(10.dp), color = CinemaIvory,
										fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
								}
							}
						}
					} else {
						Image(painterResource(R.drawable.movie_detail_play), null, Modifier.size(24.dp))
					}
					Spacer(Modifier.height(20.dp))
					Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x66ffffff), CircleShape)) {
						Box(Modifier.fillMaxWidth(.41f).fillMaxHeight().background(CinemaIvory, CircleShape))
					}
					Spacer(Modifier.height(15.dp))
				}
			}
			val clearance = subtitleOffset(offset, inset, maxHeight.value.toInt())
			SubtitleStylePreview(preferences, bottomPaddingFraction = clearance)
		}
	}
}
