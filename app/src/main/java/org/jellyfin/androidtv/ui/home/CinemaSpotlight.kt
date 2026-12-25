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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
): List<BaseItemDto> {
	fun valid(item: BaseItemDto) = item.type == BaseItemKind.MOVIE && item.canPlay() &&
		!item.name.isNullOrBlank() && item.id.toString() !in ignored
	val available = movies.filter(::valid)
	val ordered = if (mode == 0) spotlightSelection(available) else available
	return (pinned.filter(::valid) + ordered).distinctBy { (it.originalTitle ?: it.name) to it.productionYear }.take(5)
}

internal suspend fun ApiClient.featuredMovies(profile: android.content.SharedPreferences): List<BaseItemDto> = withContext(Dispatchers.IO) {
	try {
		val mode = profile.getInt(org.jellyfin.androidtv.ui.settings.CAROUSEL, 0)
		val ignored = profile.members(MUTED)
		val pins = profile.members(FEATURED).sorted().mapNotNull { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
		val cacheKey = listOf(mode, pins, ignored.sorted()).joinToString("|")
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
		val selection = featureCandidates(films, pinned, ignored, mode).ifEmpty {
			if (mode == 0) emptyList() else featureCandidates(candidates(0), emptyList(), ignored, 0)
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
	start: FocusRequester, rows: FocusRequester, menu: FocusRequester, shelfTop: Dp,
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
			.offset(87.dp, 243.5.dp)
			.onPreviewKeyEvent {
				if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
					if (rows.requestFocus()) onDown()
					true
				} else false
			}
			.focusGroup(),
		horizontalArrangement = Arrangement.spacedBy(12.dp),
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
				.focusProperties { left = info; right = dice }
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
		HeroButton("Tonight’s Pick", R.drawable.ic_shuffle,
			Modifier.focusRequester(dice).focusProperties {
				left = heart
				right = if (total > 1) previous else FocusRequester.Cancel
			},
		) { picking = true }
	}
	if (total > 1) {
		Row(
			Modifier.fillMaxWidth().padding(end = 37.5.dp, top = shelfTop - 1.dp).focusGroup(),
			horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
			verticalAlignment = Alignment.CenterVertically,
		) {
			fun change(delta: Int) { onStep((index + delta + total) % total) }
			FeatureArrow(true, Modifier.focusRequester(previous).focusProperties {
				left = dice
				right = next
				up = start
				down = rows
			}.onPreviewKeyEvent {
				if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
					if (rows.requestFocus()) onDown()
					true
				} else false
			}) { change(-1) }
			Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
				repeat(total) {
					val emphasis by animateFloatAsState(if (index == it) 1f else 0f, tween(if (reduced) 0 else 240), label = "Feature indicator")
					Box(Modifier.size((4.5f + 11f * emphasis).dp, 4.5.dp)
						.background(CinemaIvory.copy(alpha = .38f + .62f * emphasis), CircleShape))
				}
			}
			FeatureArrow(false, Modifier.focusRequester(next).focusProperties {
				left = previous
				right = FocusRequester.Cancel
				up = start
				down = rows
			}.onPreviewKeyEvent {
				if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
					if (rows.requestFocus()) onDown()
					true
				} else false
			}) { change(1) }
		}
	}
}

@Composable
private fun FeatureArrow(previous: Boolean, modifier: Modifier, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick, modifier = modifier.size(25.dp).semantics {
			contentDescription = if (previous) "Previous feature" else "Next feature"
		},
		shape = CircleShape, colors = navigationColors(Color(0xA32B303A)),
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
