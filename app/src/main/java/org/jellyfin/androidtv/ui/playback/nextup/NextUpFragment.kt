// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.nextup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.NEXTUP_TIMER_DISABLED
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ProgressButton
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.ui.composable.FixedMotionDurationScale
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.QueueTarget
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.episodeGap
import org.jellyfin.androidtv.ui.requests.rememberRequestAccess
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.UUID
import kotlin.math.ceil

@Composable
fun NextUpScreen(itemId: UUID, remainingMs: Int = -1) {
	val navigation = koinInject<NavigationRepository>()
	val background = koinInject<BackgroundService>()
	val queue = koinInject<VideoQueueManager>()
	val target = remember(queue, itemId) { QueueTarget(queue, itemId) }
	val viewModel = koinViewModel<NextUpViewModel>()
	val state by viewModel.state.collectAsState()
	val loaded by viewModel.item.collectAsState()

	LaunchedEffect(itemId) { viewModel.setItemId(itemId) }
	LaunchedEffect(queue) { queue.sleepTimer.watch { viewModel.close() } }
	LaunchedEffect(state) {
		when (state) {
			NextUpState.PLAY_NEXT -> if (!target.canStart(loaded?.baseItem)) navigation.goBack()
			else navigation.navigate(Destinations.videoPlayer(0), true)
			NextUpState.CLOSE, NextUpState.NO_DATA -> navigation.goBack()
			else -> Unit
		}
	}
	val item = loaded?.takeIf { it.id == itemId } ?: return
	val episode = item.baseItem
	val gap = remember(item.id) {
		val position = queue.getCurrentMediaPosition()
		val items = queue.getCurrentVideoQueue()
		if (queue.shuffled || items.getOrNull(position)?.id != item.id) null
		else episodeGap(items.getOrNull(position - 1), items.getOrNull(position))
	}
	val hidden = concealEpisode(episode, SilkfinPrefs.spoilers(LocalContext.current))
	val api = koinInject<ApiClient>()
	val series by produceState<BaseItemDto?>(null, item.id, hidden, gap) {
		if (!hidden && gap == null) return@produceState
		val id = episode.seriesId ?: return@produceState
		value = try {
			val show by api.userLibraryApi.getItem(itemId = id)
			show.takeIf { it.id == id && it.type == BaseItemKind.SERIES }
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			null
		}
	}
	val request: (() -> Unit)? = if (gap != null && !episode.seriesName.isNullOrBlank()) {
		val user by koinInject<UserRepository>().currentUser.collectAsState()
		val client = rememberRequestAccess(api, koinInject<SessionRepository>(), user).client
		if (client != null) ({
			val tmdb = series?.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }?.value?.toIntOrNull()
			navigation.navigate(Destinations.requestSearch(episode.seriesName.orEmpty(), tmdb), true)
		}) else null
	} else null
	val art = if (hidden) series else episode
	LaunchedEffect(art) { background.setBackground(art) }
	Box(Modifier.fillMaxSize().background(Color(0xff090a0d))) {
		if (art != null) AppBackground()
		Box(Modifier.matchParentSize().background(Brush.verticalGradient(
			0f to Color(0x5605080a), .39f to Color(0x1405080a), 1f to Color(0xfc090a0d),
		)))
		Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
			0f to Color(0x8209080c), .68f to Color.Transparent,
		)))
		val isEpisode = episode.type == BaseItemKind.EPISODE
		if (!isEpisode) CinemaTitle(episode.seriesName ?: item.title, art, Modifier.overscan().size(315.dp, 80.dp))
		val alignment = if (isEpisode) Alignment.BottomEnd else Alignment.BottomCenter
		NextUpOverlay(Modifier.align(alignment), item, viewModel::playNext, viewModel::close,
			gap, request, hidden, remainingMs)
	}
}

internal fun concealEpisode(item: BaseItemDto, enabled: Boolean) =
	enabled && item.type == BaseItemKind.EPISODE && item.userData?.played != true

internal fun nextUpAutomatic(timeout: Int, gap: String?, remainingMs: Int = -1) =
	gap == null && timeout > NEXTUP_TIMER_DISABLED && remainingMs != 0

internal fun countdownStart(timeout: Int, remainingMs: Int): Float =
	if (remainingMs >= 0 && timeout > 0) 1f - remainingMs.coerceAtMost(timeout).toFloat() / timeout else 0f

internal fun countdownSeconds(timeout: Int, progress: Float): Int =
	ceil(timeout * (1.0 - progress.coerceIn(0f, 1f)) / 1000).toInt().coerceAtLeast(0)

@Composable
fun NextUpOverlay(
	modifier: Modifier = Modifier,
	item: NextUpItemData,
	onConfirm: () -> Unit,
	onCancel: () -> Unit,
	gap: String? = null,
	onRequest: (() -> Unit)? = null,
	hideSpoilers: Boolean = false,
	remainingMs: Int = -1,
) {
	val api = koinInject<ApiClient>()
	val timeout = koinInject<UserPreferences>()[UserPreferences.nextUpTimeout]
	val countdown = remember(item.id, timeout, remainingMs) {
		Animatable(countdownStart(timeout, remainingMs))
	}
	val play = remember { FocusRequester() }
	var automatic by remember(item.id, gap, timeout, remainingMs) { mutableStateOf(nextUpAutomatic(timeout, gap, remainingMs)) }
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	LaunchedEffect(item.id) { play.requestFocus() }
	LaunchedEffect(item.id, automatic, lifecycle) {
		if (!automatic) return@LaunchedEffect
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			withContext(FixedMotionDurationScale) {
				countdown.animateTo(1f, tween((timeout * (1f - countdown.value)).toInt(), easing = LinearEasing))
			}
			if (automatic) onConfirm()
		}
	}
	val remaining by remember(item.id, timeout) { derivedStateOf { countdownSeconds(timeout, countdown.value) } }
	if (item.baseItem.type == BaseItemKind.EPISODE) {
		BackHandler {
			automatic = false
			onCancel()
		}
		EpisodeEndCard(item.baseItem, item.thumbnail, hideSpoilers, modifier.overscan(), gap, backHint = true) {
			if (gap == null) {
				EpisodePlayAction(
					progress = { if (automatic) countdown.value else 1f },
					modifier = Modifier.focusRequester(play),
					onPlay = { automatic = false; onConfirm() },
				)
			} else {
				// A gap is never automatic. Start on Cancel so OK cannot skip unseen episodes.
				val padding = PaddingValues(horizontal = 11.dp)
				Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
					Button(onClick = onCancel, modifier = Modifier.focusRequester(play), contentPadding = padding) { Text("Cancel") }
					Button(onClick = onConfirm, contentPadding = padding) { Text("Skip ahead") }
					if (onRequest != null) Button(onClick = onRequest, contentPadding = padding) { Text("Requests") }
				}
			}
		}
		return
	}

	val duration = item.baseItem.runTimeTicks?.div(600_000_000L)?.takeIf { it > 0 }?.let { "$it min" }
	Row(
		modifier.overscan().fillMaxWidth()
			.background(Color(0xe4151619), RoundedCornerShape(19.dp))
			.border(.7.dp, Color(0x34ffffff), RoundedCornerShape(19.dp))
			.padding(20.dp),
		horizontalArrangement = Arrangement.spacedBy(26.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		item.thumbnail?.let { thumbnail ->
			val aspect = thumbnail.aspectRatio?.takeIf { it > 0 } ?: 16f / 9
			val shape = RoundedCornerShape(13.dp)
			AsyncImage(
				modifier = Modifier.height(157.dp).aspectRatio(aspect.coerceIn(.68f, 1.78f))
					.clip(shape).border(.7.dp, Color(0x36ffffff), shape),
				url = thumbnail.getUrl(api, maxWidth = 720),
				blurHash = thumbnail.blurHash,
				aspectRatio = aspect,
				scaleType = ImageView.ScaleType.CENTER_CROP,
			)
		}
		Column(Modifier.weight(1f)) {
			val status = if (automatic && remaining > 0) "Up next in ${remaining}s" else "Up next"
			Text(listOfNotNull(status, duration).joinToString("   ·   "),
				color = Color(0xffd0d0d4),
				fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .5.sp)
			Spacer(Modifier.height(6.dp))
			val name = item.baseItem.name?.takeIf { it.isNotBlank() } ?: item.title
			Text(name, fontSize = 27.sp,
				fontWeight = FontWeight.SemiBold, letterSpacing = (-.65).sp,
				color = CinemaIvory, overflow = TextOverflow.Ellipsis, maxLines = 2)
			val summary = item.baseItem.overview?.trim()?.takeIf { it.isNotBlank() }
			if (summary != null) {
				Spacer(Modifier.height(7.dp))
				Text(summary, color = Color(0xffdadad8), fontSize = 14.sp,
					maxLines = 2, overflow = TextOverflow.Ellipsis)
			}
			Spacer(Modifier.height(20.dp))
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				ProgressButton(
					progress = if (automatic) countdown.value else 0f,
					onClick = { automatic = false; onConfirm() },
					modifier = Modifier.focusRequester(play),
				) {
					Icon(painterResource(R.drawable.wave_play), null, Modifier.size(14.dp))
					Spacer(Modifier.width(8.dp))
					Text("Play now")
				}
				Button(onClick = onCancel, modifier = Modifier.onFocusChanged { if (it.isFocused) automatic = false }) {
					Text("Cancel")
				}
			}
		}
	}
}

class NextUpFragment : Fragment() {
	companion object {
		const val ARGUMENT_ITEM_ID = "item_id"
		const val ARGUMENT_REMAINING_MS = "remaining_ms"
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	) = content {
		val id = remember(arguments) { arguments?.getString(ARGUMENT_ITEM_ID)?.toUUIDOrNull() }
		if (id != null) NextUpScreen(itemId = id, remainingMs = arguments?.getInt(ARGUMENT_REMAINING_MS, -1) ?: -1)
	}
}
