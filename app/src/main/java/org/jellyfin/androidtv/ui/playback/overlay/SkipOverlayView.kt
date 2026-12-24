// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.util.AttributeSet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.SkipPrompt

class SkipOverlayView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyle: Int = 0
) : AbstractComposeView(context, attrs, defStyle) {
	private var prompts = emptyList<SkipPrompt>()
	private var current: SkipPrompt? by mutableStateOf(null)
	private var dismissed by mutableStateOf(false)
	var skipUiEnabled by mutableStateOf(true)
	val visible get() = skipUiEnabled && current != null && !dismissed
	val targetPositionMs get() = current?.endMs

	internal fun replacePrompts(items: List<SkipPrompt>) {
		prompts = items
		current = null
		dismissed = false
	}

	// Track the actual player position, including resume and seek into or out of an intro.
	fun setCurrentPositionMs(position: Long) {
		val next = prompts.firstOrNull { it.contains(position) }
		if (current != next) {
			current = next
			dismissed = false
		}
	}

	fun dismissPrompt() { dismissed = true }

	@Composable
	override fun Content() {
		val action = current
		LaunchedEffect(action, visible) {
			if (visible) {
				delay(MediaSegmentRepository.AskToSkipAutoHideDuration)
				if (current == action) dismissPrompt()
			}
		}
		Box(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 38.dp), contentAlignment = Alignment.BottomEnd) {
			AnimatedVisibility(visible, enter = fadeIn(tween(190)) + slideInHorizontally(tween(220)) { it / 6 }, exit = fadeOut(tween(150))) {
				val ink = Color(0xff141416)
				Row(
					modifier = Modifier.shadow(7.dp, CircleShape).background(CinemaIvory, CircleShape)
						.padding(horizontal = 18.dp, vertical = 10.dp),
					horizontalArrangement = Arrangement.spacedBy(9.dp),
					verticalAlignment = Alignment.CenterVertically,
				) {
					Icon(painterResource(R.drawable.btr_skip), null, Modifier.size(17.dp), tint = ink)
					Text(action?.label.orEmpty(), color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
				}
			}
		}
	}
}
