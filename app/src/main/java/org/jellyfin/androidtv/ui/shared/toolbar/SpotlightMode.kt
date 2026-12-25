package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.home.CinemaMetadata
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType

internal const val SPOTLIGHT_DELAY_MS = 20_000L
internal const val AMBIENT_DELAY_MS = 60_000L

internal enum class SpotlightAction(val label: String) {
	Play("Play"), Resume("Resume"), Details("More Info")
}

internal fun BaseItemDto.spotlightAction(): SpotlightAction? {
	if (name.isNullOrBlank() || locationType == LocationType.OFFLINE || locationType == LocationType.VIRTUAL) return null
	return when (type) {
		BaseItemKind.SERIES -> SpotlightAction.Details
		BaseItemKind.EPISODE, BaseItemKind.MOVIE -> when {
			!canPlay() || mediaSources.orEmpty().size > 1 -> SpotlightAction.Details
			(userData?.playbackPositionTicks ?: 0L) > 0L -> SpotlightAction.Resume
			else -> SpotlightAction.Play
		}
		else -> null
	}
}

// The actual focused view stays in the browser so waking the TV preserves its exact row and column.
@Composable
internal fun SpotlightTitle(item: BaseItemDto, activate: () -> Unit) {
	val action = item.spotlightAction() ?: return
	val episode = item.type == BaseItemKind.EPISODE
	val title = if (episode) item.seriesName ?: item.name else item.name
	val clear = CinemaNight.copy(alpha = 0f)
	Box(Modifier.fillMaxSize()
		.background(Brush.horizontalGradient(0f to CinemaNight.copy(.78f), .38f to CinemaNight.copy(.43f), .77f to clear))
		.background(Brush.verticalGradient(.4f to clear, 1f to CinemaNight.copy(.93f)))) {
		Column(Modifier.align(Alignment.BottomStart).padding(start = 58.dp, bottom = 52.dp).width(468.dp)) {
			CinemaTitle(title.orEmpty(), item, Modifier.size(377.dp, 119.dp))
			Spacer(Modifier.height(20.dp))
			CinemaMetadata(item)
			Spacer(Modifier.height(19.dp))
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				Row(Modifier.height(38.dp).clip(CircleShape).background(CinemaIvory)
					.focusProperties { canFocus = false }.clickable(role = Role.Button, onClick = activate)
					.padding(horizontal = 23.dp),
					verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
					Icon(painterResource(if (action == SpotlightAction.Details) R.drawable.wave_info else R.drawable.wave_play),
						null, Modifier.size(15.dp), tint = CinemaNight)
					Text(action.label, color = CinemaNight, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
				}
				if (episode) {
					val number = listOfNotNull(item.parentIndexNumber?.let { "S$it" }, item.indexNumber?.let { "E$it" }).joinToString(" ")
					val caption = listOf(number, item.name.orEmpty()).filter { it.isNotBlank() }.joinToString("   ·   ")
					Text(caption, color = CinemaIvory, fontSize = 14.sp, maxLines = 1,
						overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
				}
			}
		}
	}
}
