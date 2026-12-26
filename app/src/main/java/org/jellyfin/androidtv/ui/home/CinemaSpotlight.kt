package org.jellyfin.androidtv.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaNotice
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.navigationColors
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.*
import org.koin.compose.koinInject
import timber.log.Timber

// Prefer the opening feature from the design when it exists in the current user's library.
// Use real server items only, with complete artwork first and no duplicate editions.
internal fun spotlightSelection(items: List<BaseItemDto>): List<BaseItemDto> = items
	.filter { it.type == BaseItemKind.MOVIE && it.canPlay() && !it.name.isNullOrBlank() }
	.sortedByDescending {
		when {
			it.backdropImageTags.isNullOrEmpty() -> 0
			it.cinemaLogo() == null -> 1
			it.productionYear == 2011 && (it.originalTitle ?: it.name) == "Drive" -> 4
			it.productionYear == 2016 && (it.originalTitle ?: it.name) == "La La Land" -> 3
			else -> 2
		}
	}
	.distinctBy { (it.originalTitle ?: it.name) to it.productionYear }
	.take(5)

internal fun featureCandidates(
	movies: List<BaseItemDto>, pinned: List<BaseItemDto>, ignored: Set<String>, mode: Int,
	scores: Map<java.util.UUID, Int> = emptyMap(), day: Int = 0,
): List<BaseItemDto> {
	fun valid(item: BaseItemDto) = item.type == BaseItemKind.MOVIE && item.canPlay() &&
		!item.name.isNullOrBlank() && item.id.toString() !in ignored
	val available = movies.filter(::valid)
	val ordered = if (mode == 0) spotlightSelection(available) else available
	fun identity(item: BaseItemDto) = (item.originalTitle ?: item.name) to item.productionYear
	val pins = pinned.filter(::valid).distinctBy(::identity)
	val selection = (pins + ordered).distinctBy(::identity).take(5)
	// Use one place in the default rotation for an unwatched film. Never displace a pin.
	if (mode != 0 || pins.size >= 5 || selection.size < 5) return selection
	val fixed = selection.take(4)
	val picks = tonightPicks(available, emptyList(), scores, ignored, null, null)
		.filter { film -> fixed.none { identity(it) == identity(film) } && !film.backdropImageTags.isNullOrEmpty() }
	return if (picks.isEmpty()) selection else fixed + picks[day % picks.size]
}

internal suspend fun ApiClient.featuredMovies(profile: android.content.SharedPreferences): List<BaseItemDto> = withContext(Dispatchers.IO) {
	try {
		val mode = profile.getInt(org.jellyfin.androidtv.ui.settings.CAROUSEL, 0)
		val ignored = profile.members(MUTED)
		val pins = profile.members(FEATURED).sorted().mapNotNull { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
		val scores = profile.scores()
		val today = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
		val cacheKey = listOf(mode, pins, ignored.sorted(), today, scores.hashCode()).joinToString("|")
		suspend fun expand(ids: List<java.util.UUID>): List<BaseItemDto> {
			if (ids.isEmpty()) return emptyList()
			val expanded = itemsApi.getItems(
				ids = ids, imageTypeLimit = 1, includeItemTypes = setOf(BaseItemKind.MOVIE),
				fields = ItemRepository.browseFields + ItemFields.MEDIA_STREAMS + ItemFields.LOCAL_TRAILER_COUNT +
					ItemFields.TAGS + ItemFields.PROVIDER_IDS,
			).content.items.associateBy { it.id }
			return ids.mapNotNull { expanded[it] }
		}
		// Cache only IDs. Revalidate access and resume data against the active server on every visit.
		if (profile.getString("bannerSource", null) == cacheKey &&
			System.currentTimeMillis() - profile.getLong("bannerTime", 0) in 0L..180_000L) {
			val ids = profile.getString("bannerIds", null).orEmpty().split(',').take(5)
				.mapNotNull { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
			val current = expand(ids).filter { it.id in pins || when (mode) {
				2 -> it.userData?.played != true
				3 -> it.userData?.isFavorite == true
				else -> true
			} }
			if (current.isNotEmpty() && current.size == ids.size) return@withContext current
		}
		val pinned = expand(pins.take(40))
		suspend fun candidates(source: Int) = itemsApi.getItems(
			includeItemTypes = setOf(BaseItemKind.MOVIE), recursive = true,
			isPlayed = false.takeIf { source == 2 }, isFavorite = true.takeIf { source == 3 },
			sortBy = setOf(if (source == 1) ItemSortBy.DATE_CREATED else ItemSortBy.COMMUNITY_RATING),
			sortOrder = setOf(SortOrder.DESCENDING), fields = ItemRepository.browseFields, limit = 40,
			imageTypeLimit = 1, enableTotalRecordCount = false,
		).content.items
		val films = if (mode == 4 || pinned.size >= 5) emptyList() else candidates(mode)
		val selection = featureCandidates(films, pinned, ignored, mode, scores, today).ifEmpty {
			if (mode == 0) emptyList() else featureCandidates(candidates(0), emptyList(), ignored, 0, scores, today)
		}
		val ids = selection.map { it.id }
		val result = if (ids.all { it in pins }) selection else expand(ids)
		if (result.isNotEmpty()) profile.edit().putString("bannerSource", cacheKey)
			.putString("bannerIds", result.joinToString(",") { it.id.toString() })
			.putLong("bannerTime", System.currentTimeMillis()).apply()
		result
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (failure: Exception) {
		Timber.w("Spotlight unavailable (%s)", failure.javaClass.simpleName)
		emptyList()
	}
}

@Composable
internal fun SpotlightControls(
	item: BaseItemDto, index: Int, total: Int,
	start: FocusRequester, rows: FocusRequester, menu: FocusRequester,
	onStep: (Int) -> Unit, onDown: () -> Unit,
) {
	val navigation = koinInject<NavigationRepository>()
	val player = koinInject<PlaybackHelper>()
	val context = LocalContext.current
	val notify = LocalCinemaNotice.current
	val scope = rememberCoroutineScope()
	val mutations = koinInject<ItemMutationRepository>()
	val favorites = remember { mutableStateMapOf<java.util.UUID, Boolean>() }
	val pending = remember { mutableStateMapOf<java.util.UUID, Boolean>() }
	val favorite = favorites[item.id] ?: (item.userData?.isFavorite == true)
	val heart = remember { FocusRequester() }
	val info = remember { FocusRequester() }
	val dice = remember { FocusRequester() }
	var picking by remember { mutableStateOf(false) }
	if (picking) SurpriseMe(tonight = true) { picking = false }
	val previous = remember { FocusRequester() }
	val next = remember { FocusRequester() }
	val reduced = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(context)
	val resume = (item.userData?.playbackPositionTicks ?: 0) > 0L
	Row(
		modifier = Modifier
			.padding(start = 87.dp, top = 243.5.dp, end = 38.dp).fillMaxWidth()
			.onPreviewKeyEvent {
				if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
					if (rows.requestFocus()) onDown()
					true
				} else false
			}
			.focusGroup(),
		horizontalArrangement = Arrangement.spacedBy(11.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		HeroButton(
			if (resume) "Resume" else "Play", R.drawable.wave_play,
			Modifier.widthIn(min = 112.dp).focusRequester(start).focusProperties { left = menu },
		) { player.retrieveAndPlay(item.id, false, context) }
		HeroButton(
			"More Info", R.drawable.wave_info,
			Modifier.focusRequester(info).focusProperties { right = heart },
		) { navigation.navigate(Destinations.itemDetails(item.id)) }
		val label = if (favorite) "Remove from favorites" else "Add to favorites"
		ButtonBase(
			modifier = Modifier.size(38.dp).focusRequester(heart)
				.focusProperties { left = info; right = if (total > 1) previous else dice }
				.border(.7.dp, Color(0x24FFFFFF), CircleShape),
			shape = CircleShape, colors = navigationColors(Color(0xC62A2B2F)),
			onClick = {
				if (pending[item.id] != true) {
					pending[item.id] = true
					scope.launch {
						try {
							favorites[item.id] = mutations.setFavorite(item.id, !favorite).isFavorite
							notify(if (favorites[item.id] == true) "Added to Favorites" else "Removed from Favorites")
						} catch (cancelled: CancellationException) {
							throw cancelled
						} catch (_: Exception) {
							notify("Couldn’t update favorites")
						} finally {
							pending.remove(item.id)
						}
					}
				}
			},
		) {
			Icon(ImageVector.vectorResource(if (favorite) R.drawable.wave_heart_active else R.drawable.wave_heart),
				label, Modifier.align(Alignment.Center).size(16.5.dp))
		}
		Spacer(Modifier.weight(1f))
		if (total > 1) {
			fun change(delta: Int) { onStep((index + delta + total) % total) }
			FeatureArrow(true, Modifier.focusRequester(previous).focusProperties {
				left = heart
				right = next
			}) { change(-1) }
			Row(Modifier.semantics { contentDescription = "Feature " + (index + 1) + " of $total" },
				horizontalArrangement = Arrangement.spacedBy(5.dp)) {
				repeat(total) {
					val emphasis by animateFloatAsState(if (index == it) 1f else 0f, tween(if (reduced) 0 else 145), label = "Feature indicator")
					Box(Modifier.size((4.5f + 11f * emphasis).dp, 4.5.dp)
						.background(CinemaIvory.copy(alpha = .46f + .54f * emphasis), CircleShape))
				}
			}
			FeatureArrow(false, Modifier.focusRequester(next).focusProperties {
				left = previous
				right = dice
			}) { change(1) }
		}
		var shuffleFocused by remember { mutableStateOf(false) }
		Box(Modifier.size(30.dp), contentAlignment = Alignment.CenterEnd) {
			if (shuffleFocused) Text("Tonight’s Pick", Modifier.wrapContentSize(Alignment.CenterEnd, unbounded = true).offset(y = (-30).dp),
				color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
			ButtonBase(
				modifier = Modifier.size(30.dp).focusRequester(dice).onFocusChanged { shuffleFocused = it.isFocused }
					.focusProperties { left = if (total > 1) next else heart; right = FocusRequester.Cancel },
				shape = CircleShape, colors = navigationColors(Color(0xB3222327)), onClick = { picking = true },
			) {
				Icon(ImageVector.vectorResource(R.drawable.ic_shuffle), "Tonight’s Pick", Modifier.align(Alignment.Center).size(15.dp))
			}
		}
	}
}

@Composable
private fun FeatureArrow(previous: Boolean, modifier: Modifier, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick, modifier = modifier.size(30.dp).semantics {
			contentDescription = if (previous) "Previous feature" else "Next feature"
		},
		shape = CircleShape, colors = navigationColors(Color(0xB3222327)),
	) {
		Icon(ImageVector.vectorResource(if (previous) R.drawable.wave_left else R.drawable.wave_right), null,
			Modifier.align(Alignment.Center).size(13.dp))
	}
}

@Composable
private fun HeroButton(text: String, icon: Int, modifier: Modifier, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick, modifier = modifier.height(38.dp).widthIn(min = 92.dp)
			.border(0.7.dp, Color(0x24FFFFFF), CircleShape),
		shape = CircleShape,
		colors = navigationColors(Color(0xC62A2B2F), CinemaIvory),
	) {
		Row(
			Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
			horizontalArrangement = Arrangement.spacedBy(7.5.dp), verticalAlignment = Alignment.CenterVertically,
		) {
			Icon(ImageVector.vectorResource(icon), null, Modifier.size(16.dp))
			Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = (-0.425).sp)
		}
	}
}
