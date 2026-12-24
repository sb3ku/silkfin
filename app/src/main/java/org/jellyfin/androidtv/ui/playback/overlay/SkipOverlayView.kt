// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.util.AttributeSet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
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
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.episodeGap
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.compose.koinInject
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
			val reduced = remember { SilkfinPrefs.reduceMotion(context) }
			val enter = if (reduced) fadeIn(tween(0)) else fadeIn(tween(190)) + slideInHorizontally(tween(220)) { it / 6 }
			AnimatedVisibility(visible, enter = enter, exit = fadeOut(tween(if (reduced) 0 else 150))) {
				Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
					if (action?.type == MediaSegmentType.OUTRO) {
						val queue = koinInject<VideoQueueManager>()
						val items = queue.getCurrentVideoQueue()
						val i = queue.getCurrentMediaPosition()
						if (!queue.shuffled && !queue.sleepTimer.stopAfterItem()) {
							creditsEpisode(items.getOrNull(i), items.getOrNull(i + 1))?.let {
								CreditsPreview(it, SilkfinPrefs.hideEpisode(context, it))
							}
						}
					}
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
}

// Never advertise a different series or an episode after a gap during the credits.
internal fun creditsEpisode(current: BaseItemDto?, next: BaseItemDto?): BaseItemDto? {
	if (current?.type != BaseItemKind.EPISODE || next?.type != BaseItemKind.EPISODE ||
		current.seriesId == null || current.seriesId != next.seriesId || episodeGap(current, next) != null) return null
	val season = current.parentIndexNumber?.takeIf { it > 0 } ?: return null
	val last = current.indexNumber?.takeIf { it > 0 } ?: return null
	return next.takeIf {
		(it.parentIndexNumber == season && it.indexNumber == maxOf(last, current.indexNumberEnd ?: last) + 1) ||
			(it.parentIndexNumber == season + 1 && it.indexNumber == 1)
	}
}

@Composable
private fun CreditsPreview(next: BaseItemDto, hidden: Boolean) {
	val shape = RoundedCornerShape(14.dp)
	Row(
		modifier = Modifier.width(311.dp).background(Color(0xf018191c), shape)
			.border(.7.dp, Color(0x35ffffff), shape).padding(10.dp),
		horizontalArrangement = Arrangement.spacedBy(13.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val image = if (hidden) next.cinemaCardImage(true, true)
			else next.itemImages[ImageType.PRIMARY] ?: next.cinemaCardImage(true)
		if (image != null) {
			AsyncImage(
				modifier = Modifier.size(111.dp, 63.dp).clip(RoundedCornerShape(8.dp)),
				url = image.getUrl(koinInject<ApiClient>(), maxWidth = 440),
				blurHash = image.blurHash, aspectRatio = 16f / 9f,
				scaleType = ImageView.ScaleType.CENTER_CROP,
			)
		}
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Text("UP NEXT   /   S${next.parentIndexNumber} E${next.indexNumber}",
				color = CinemaIvory.copy(.72f), fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1)
			val title = if (hidden) next.seriesName else next.name
			Text(title?.takeIf { it.isNotBlank() } ?: "Next episode", color = CinemaIvory, fontSize = 15.sp,
				fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
		}
	}
}
