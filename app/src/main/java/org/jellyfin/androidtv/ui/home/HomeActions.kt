package org.jellyfin.androidtv.ui.home

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Row
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.CinemaShelfCard
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.requests.RequestButton
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaNotice
import org.jellyfin.androidtv.ui.shared.toolbar.genreNames
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.*
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject

// Keep Jellyfin's resume point. Playing this title again makes it eligible for the shelf.
internal val BaseItemDto.resumeKey get() = "$id/${userData?.playbackPositionTicks}/${userData?.lastPlayedDate}"

internal fun BaseItemDto.canResumeDirectly() =
	(type == BaseItemKind.MOVIE || type == BaseItemKind.EPISODE) && canResume && canPlay() &&
		locationType != LocationType.OFFLINE && locationType != LocationType.VIRTUAL &&
		(mediaSourceCount ?: mediaSources?.size ?: 1) == 1

internal class HomeResumeAdapter(
	context: Context, def: BrowseRowDef, presenter: CardPresenter, rows: MutableObjectAdapter<Row>,
) : ItemRowAdapter(
	context, def.resumeQuery.copy(fields = def.resumeQuery.fields.orEmpty() + ItemFields.MEDIA_SOURCE_COUNT),
	def.chunkSize, def.preferParentThumb, def.isStaticHeight, presenter, rows,
) {
	private val prefs = SilkfinPrefs.store(context)
	private val hidden get() = prefs.getStringSet("hiddenResume", emptySet()).orEmpty()

	fun visible(items: List<BaseItemDto>): List<BaseItemDto> {
		val omitted = hidden
		return items.filterNot { it.resumeKey in omitted }
	}

	fun dismiss(item: BaseItemDto, hide: Boolean) {
		if (hide) {
			val keep = hidden.filterNot { it.startsWith("${item.id}/") }
			prefs.edit().putStringSet("hiddenResume", keep.toSet() + item.resumeKey).apply()
		}
		val card = firstOrNull { (it as? BaseRowItem)?.baseItem?.id == item.id } ?: return
		if (size() == 1) removeRow() else remove(card)
	}
}

@Composable
internal fun ContinueActions(item: BaseItemDto, onDismiss: () -> Unit, onRemove: (hide: Boolean) -> Unit) {
	val context = LocalContext.current
	val player = koinInject<PlaybackHelper>()
	val navigation = koinInject<NavigationRepository>()
	val mutations = koinInject<ItemMutationRepository>()
	val scope = rememberCoroutineScope()
	val notify = LocalCinemaNotice.current
	var busy by remember { mutableStateOf(false) }
	val title = if (item.type == BaseItemKind.EPISODE) listOfNotNull(
		item.seriesName ?: "Episode", item.parentIndexNumber?.let { "S$it" }, item.indexNumber?.let { "E$it" },
	).joinToString("  ") else item.name ?: CONTINUE
	HomeDialog(title, onDismiss) {
		Text("Remove from row hides this title on this TV until you play it again. Your saved position stays intact.",
			fontSize = 14.sp, color = Color(0xFFCECED3))
		Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			RequestButton("Cancel", onClick = onDismiss)
			RequestButton("Details", enabled = !busy) {
				onDismiss()
				navigation.navigate(Destinations.itemDetails(item.id))
			}
			RequestButton("Play from start", icon = R.drawable.wave_play, enabled = !busy) {
				onDismiss()
				player.retrieveAndPlay(listOf(item.id), false, 0L, 0, context)
			}
		}
		Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			RequestButton(if (busy) "Saving…" else "Mark watched", enabled = !busy) {
				busy = true
				scope.launch {
					try {
						mutations.setPlayed(item.id, true)
						onRemove(false)
						notify("Marked as watched")
					} catch (cancelled: CancellationException) {
						throw cancelled
					} catch (_: Exception) {
						busy = false
						notify("Couldn’t update watch history")
					}
				}
			}
			RequestButton("Remove from row", enabled = !busy) { onRemove(true) }
		}
	}
}

internal fun surpriseCandidates(catalog: List<BaseItemDto>, maxMinutes: Int?) =
	cinemaGroups(catalog).mapNotNull { editions ->
		if (editions.any { it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0L }) null
		else editions.firstOrNull {
			it.type == BaseItemKind.MOVIE && it.canPlay() && !it.name.isNullOrBlank() &&
				it.locationType != LocationType.OFFLINE && it.locationType != LocationType.VIRTUAL &&
				(maxMinutes == null || (it.runTimeTicks ?: 0L) in 1L..(maxMinutes * 600_000_000L))
		}
	}

private val moods = linkedMapOf(
	"Lighthearted" to setOf("Comedy", "Family", "Animation"),
	"On edge" to setOf("Thriller", "Crime", "Horror", "Mystery"),
	"Epic" to setOf("Adventure", "Fantasy", "Science Fiction", "Action"),
	"Reflective" to setOf("Drama", "History", "Documentary"),
	"Romantic" to setOf("Romance", "Music"),
)

internal fun tonightPicks(
	movies: List<BaseItemDto>, history: List<BaseItemDto>, scores: Map<java.util.UUID, Int>,
	ignored: Set<String>, mood: String?, minutes: Int?,
): List<BaseItemDto> {
	val allowed = movies.filterNot { it.id.toString() in ignored }
	val recent = history.filterNot { it.id.toString() in ignored }.take(8)
	val interests = interestScores(allowed, recent, scores)
	val genres = moods[mood]
	return surpriseCandidates(allowed, minutes).filter { film ->
		(scores[film.id] ?: 3) >= 3 && (genres == null || film.genres.orEmpty().any { it in genres })
	}.sortedByDescending { film ->
		film.genres.orEmpty().sumOf { interests[it] ?: 0 } + (film.communityRating ?: 0f)
	}
}

@Composable
internal fun SurpriseMe(tonight: Boolean = false, onDismiss: () -> Unit) {
	val context = LocalContext.current
	val player = koinInject<PlaybackHelper>()
	val api = koinInject<ApiClient>()
	val navigation = koinInject<NavigationRepository>()
	val scope = rememberCoroutineScope()
	val lengths = listOf(null, 90, 120, 150)
	var genres by remember { mutableStateOf(listOf<String?>(null)) }
	var genre by remember { mutableIntStateOf(0) }
	var duration by remember { mutableIntStateOf(0) }
	var result by remember { mutableStateOf<BaseItemDto?>(null) }
	var busy by remember { mutableStateOf(false) }
	var message by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(api) {
		if (tonight) {
			genres = listOf(null) + moods.keys
			return@LaunchedEffect
		}
		try {
			val movies = withContext(Dispatchers.IO) {
				api.genresApi.getGenres(includeItemTypes = setOf(BaseItemKind.MOVIE), enableImages = false)
			}
			genres = listOf(null) + genreNames(movies.content.items.map { it.name })
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			message = "Genres unavailable. You can still pick by runtime."
		}
	}
	fun choose() {
		if (busy) return
		busy = true
		message = null
		val selected = genres[genre]
		val limit = lengths[duration]
		scope.launch {
			try {
				val picks = withContext(Dispatchers.IO) {
					val movies = api.itemsApi.getItems(
						includeItemTypes = setOf(BaseItemKind.MOVIE), recursive = true, genres = selected?.takeUnless { tonight }?.let { setOf(it) },
						sortBy = setOf(ItemSortBy.RANDOM), fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.GENRES),
						isPlayed = if (tonight) null else false, imageTypeLimit = 1, limit = 300, enableTotalRecordCount = false,
					).content.items
					val prefs = SilkfinPrefs.store(context)
					val ignored = prefs.members(MUTED)
					if (tonight) {
						val history = try { api.watchedHistory() }
						catch (cancelled: CancellationException) { throw cancelled }
						catch (_: Exception) { emptyList() }
						tonightPicks(movies, history, prefs.scores(), ignored, selected, limit)
					} else surpriseCandidates(movies, limit).filterNot { it.id.toString() in ignored }
				}
				val next = picks.firstOrNull { it.id != result?.id }
				if (next != null) result = next
				else message = "No other matches. Try a different filter or runtime."
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				message = "Couldn't load your library. Try again."
			} finally {
				busy = false
			}
		}
	}
	HomeDialog(if (tonight) "Tonight’s Pick" else "Surprise Me", onDismiss) {
		Text(if (tonight) "Choose a mood and a runtime. Your views and ratings guide the pick." else "Pick an unwatched movie from your library.", color = Color(0xFFCECED3), fontSize = 14.sp)
		Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			RequestButton(genres[genre] ?: if (tonight) "Any mood" else "Any genre", Modifier.width(190.dp), enabled = !busy && genres.size > 1) {
				genre = (genre + 1) % genres.size
				result = null
				message = null
			}
			RequestButton(lengths[duration]?.let { "Up to $it min" } ?: "Any runtime", Modifier.width(136.dp), enabled = !busy) {
				duration = (duration + 1) % lengths.size
				result = null
				message = null
			}
			RequestButton(if (busy) "Choosing…" else if (result == null) "Pick a movie" else "Pick again",
				icon = R.drawable.ic_shuffle) { choose() }
			RequestButton("Back", onClick = onDismiss)
		}
		message?.let { Text(it, color = CinemaIvory, fontSize = 14.sp) }
		result?.let { movie ->
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
				CinemaShelfCard(movie, focused = false, landscape = false)
				Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
					Text(movie.name.orEmpty(), color = CinemaIvory, maxLines = 2, fontSize = 22.sp)
					Text(listOfNotNull(movie.productionYear, cinemaRuntime(movie.runTimeTicks?.ticks?.inWholeMinutes),
						movie.genres?.firstOrNull()).joinToString("  ·  "), color = Color(0xFFCECED3), fontSize = 14.sp)
					Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						RequestButton("Play", icon = R.drawable.wave_play, enabled = !busy) {
							onDismiss()
							player.retrieveAndPlay(movie.id, false, context)
						}
						RequestButton("More Info", icon = R.drawable.wave_info, enabled = !busy) {
							onDismiss()
							navigation.navigate(Destinations.itemDetails(movie.id))
						}
					}
				}
			}
		}
	}
}
