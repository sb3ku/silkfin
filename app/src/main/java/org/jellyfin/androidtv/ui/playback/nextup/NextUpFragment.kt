// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.nextup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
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
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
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
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.UUID
import kotlin.math.ceil

@Composable
fun NextUpScreen(itemId: UUID) {
	val navigation = koinInject<NavigationRepository>()
	val background = koinInject<BackgroundService>()
	val viewModel = koinViewModel<NextUpViewModel>()
	val state by viewModel.state.collectAsState()
	val loaded by viewModel.item.collectAsState()

	LaunchedEffect(itemId) { viewModel.setItemId(itemId) }
	LaunchedEffect(state) {
		when (state) {
			NextUpState.PLAY_NEXT -> navigation.navigate(Destinations.videoPlayer(0), true)
			NextUpState.CLOSE, NextUpState.NO_DATA -> navigation.goBack()
			else -> Unit
		}
	}
	val item = loaded ?: return
	LaunchedEffect(item.id) { background.setBackground(item.baseItem) }
	Box(Modifier.fillMaxSize().background(Color(0xff090a0d))) {
		AppBackground()
		Box(Modifier.matchParentSize().background(Brush.verticalGradient(
			0f to Color(0x4105080a), .36f to Color(0x1405080a), 1f to Color(0xf2090a0d),
		)))
		CinemaTitle(item.baseItem.seriesName ?: item.title, item.baseItem,
			Modifier.overscan().size(315.dp, 80.dp))
		NextUpOverlay(Modifier.align(Alignment.BottomCenter), item, viewModel::playNext, viewModel::close)
	}
}

internal fun countdownSeconds(timeout: Int, progress: Float): Int =
	ceil(timeout * (1.0 - progress.coerceIn(0f, 1f)) / 1000).toInt().coerceAtLeast(0)

@Composable
fun NextUpOverlay(
	modifier: Modifier = Modifier,
	item: NextUpItemData,
	onConfirm: () -> Unit,
	onCancel: () -> Unit,
) {
	val api = koinInject<ApiClient>()
	val timeout = koinInject<UserPreferences>()[UserPreferences.nextUpTimeout]
	val countdown = remember(item.id) { Animatable(0f) }
	val play = remember { FocusRequester() }
	var automatic by remember(item.id) { mutableStateOf(timeout > NEXTUP_TIMER_DISABLED) }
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
	val episode = item.baseItem.type == BaseItemKind.EPISODE
	val label = if (episode) "Next Episode" else "Up Next"
	val number = if (episode) listOfNotNull(
		item.baseItem.parentIndexNumber?.let { "S$it" }, item.baseItem.indexNumber?.let { "E$it" }
	).joinToString(" ") else ""
	val remaining by remember(item.id, timeout) { derivedStateOf { countdownSeconds(timeout, countdown.value) } }
	Row(
		modifier.overscan().fillMaxWidth().padding(bottom = 16.dp),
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
			Text(if (automatic && remaining > 0) "$label in ${remaining}s" else label,
				color = Color(0xffd0d0d4), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
			Spacer(Modifier.height(6.dp))
			val name = item.baseItem.name?.takeIf { it.isNotBlank() } ?: item.title
			Text(if (number.isEmpty()) name else "$number  ·  $name", fontSize = 27.sp,
				fontWeight = FontWeight.SemiBold, letterSpacing = (-.65).sp,
				color = CinemaIvory, overflow = TextOverflow.Ellipsis, maxLines = 2)
			Spacer(Modifier.height(20.dp))
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				ProgressButton(
					progress = if (automatic) countdown.value else 0f,
					onClick = { automatic = false; onConfirm() },
					modifier = Modifier.focusRequester(play),
				) {
					Icon(painterResource(R.drawable.wave_play), null, Modifier.size(14.dp))
					Spacer(Modifier.width(8.dp))
					Text("Play Now")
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
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	) = content {
		val id = remember(arguments) { arguments?.getString(ARGUMENT_ITEM_ID)?.toUUIDOrNull() }
		if (id != null) NextUpScreen(itemId = id)
	}
}
