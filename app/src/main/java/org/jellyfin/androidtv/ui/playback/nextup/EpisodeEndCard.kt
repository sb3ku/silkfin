package org.jellyfin.androidtv.ui.playback.nextup

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.ui.itemdetail.detailNumber
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

internal fun episodeEndTitle(name: String?, series: String?, hidden: Boolean): String =
	name?.takeIf { !hidden && it.isNotBlank() } ?: series?.takeIf { it.isNotBlank() } ?: "Next episode"

// The player owns the remote during credits. Only the post-playback screen needs a focusable button.
@Composable
internal fun EpisodeEndCard(
	episode: BaseItemDto,
	thumbnail: JellyfinImage?,
	hidden: Boolean,
	modifier: Modifier = Modifier,
	gap: String? = null,
	backHint: Boolean = false,
	action: @Composable () -> Unit,
) {
	val image = if (hidden && thumbnail != null) episode.cinemaCardImage(true, hideEpisode = true) else thumbnail
	val number = episode.detailNumber()
	val shape = RoundedCornerShape(13.dp)
	val panel = Color(0xff17181b)
	Column(
		modifier.width(when {
			gap != null -> 354.dp
			image != null -> 296.dp
			else -> 184.dp
		})
			.shadow(9.dp, shape).clip(shape).background(panel).border(.7.dp, Color(0x35ffffff), shape),
	) {
		Box(Modifier.fillMaxWidth()) {
			if (image != null) Box(Modifier.matchParentSize()) {
				val art = Modifier.width(137.dp).fillMaxHeight()
				AsyncImage(
					modifier = art.clipToBounds(),
					url = image.getUrl(koinInject<ApiClient>(), maxWidth = 540),
					blurHash = image.blurHash, aspectRatio = 16f / 9f, scaleType = ImageView.ScaleType.CENTER_CROP,
				)
				if (number != null) Box(art.background(Brush.verticalGradient(
					.48f to Color.Transparent, 1f to Color(0xba000000),
				)))
				Box(art.background(Brush.horizontalGradient(
					.6f to panel.copy(alpha = 0f), .96f to panel,
				)))
				if (number != null) {
					Text(number, Modifier.align(Alignment.BottomStart).padding(start = 11.dp, bottom = 9.dp),
						fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .5.sp,
						color = CinemaIvory, maxLines = 1)
				}
			}
			Column(
				Modifier.fillMaxWidth().heightIn(min = 90.dp)
					.padding(start = if (image != null) 132.dp else 14.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
				verticalArrangement = Arrangement.Center,
			) {
				if (image == null) {
					Text(number ?: "UP NEXT", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
						letterSpacing = .8.sp, color = CinemaMuted, maxLines = 1)
					Spacer(Modifier.height(5.dp))
				}
				Text(
					episodeEndTitle(episode.name, episode.seriesName, hidden),
					fontSize = 15.sp, lineHeight = 18.sp, letterSpacing = (-.35).sp, fontWeight = FontWeight.SemiBold,
					color = CinemaIvory, maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				if (gap == null) {
					Spacer(Modifier.height(10.dp))
					action()
					if (backHint) DismissHint(episode)
				}
			}
		}
		if (gap != null) Column(Modifier.padding(13.dp)) {
			Text(gap, color = Color(0xfff0cc99), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
			Spacer(Modifier.height(10.dp))
			action()
		}
	}
}

@Composable
private fun DismissHint(episode: BaseItemDto) {
	val context = LocalContext.current
	val store = remember(episode.id) { SilkfinPrefs.store(context) }
	val first = remember(store, episode.id) { !store.getBoolean("seen_play_next_back", false) }
	if (!first) return
	LaunchedEffect(store) { store.edit().putBoolean("seen_play_next_back", true).apply() }
	Row(Modifier.width(139.dp).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.Center) {
		Icon(painterResource(R.drawable.wave_back), null, Modifier.size(11.dp), tint = CinemaMuted)
		Text("Back to dismiss", Modifier.padding(start = 4.dp), fontSize = 11.sp,
			fontWeight = FontWeight.Medium, color = CinemaMuted, maxLines = 1)
	}
}

@Composable
internal fun EpisodePlayAction(
	progress: () -> Float,
	modifier: Modifier = Modifier,
	onPlay: (() -> Unit)? = null,
) {
	val button = modifier.size(139.dp, 30.dp).clip(CircleShape)
		.background(Color(0xff3d3e42)).border(.8.dp, CinemaIvory.copy(alpha = .64f), CircleShape)
	Box(if (onPlay != null) button.clickable(role = Role.Button, onClick = onPlay) else button) {
		PlayNextLabel(Modifier.matchParentSize(), CinemaIvory)
		// Clip the second label with the fill so the lettering stays legible at every position.
		PlayNextLabel(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
			clipRect(right = size.width * progress().coerceIn(0f, 1f)) {
				drawRect(CinemaIvory)
				this@drawWithContent.drawContent()
			}
		}, Color(0xff141416))
	}
}

@Composable
private fun PlayNextLabel(modifier: Modifier, color: Color) {
	Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
		Icon(painterResource(R.drawable.wave_play), null, Modifier.size(12.dp), tint = color)
		Spacer(Modifier.width(7.dp))
		Text("Play next", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
	}
}
