package org.jellyfin.androidtv.ui.home

import android.content.Context
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.playback.episodeGap
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.*
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import timber.log.Timber

// Keep Jellyfin's resume point. Playing this title again makes it eligible for the shelf.
internal val BaseItemDto.resumeKey get() = "$id/${userData?.playbackPositionTicks}/${userData?.lastPlayedDate}"
internal val BaseItemDto.storyId get() = if (type == BaseItemKind.EPISODE) seriesId ?: id else id

private fun BaseItemDto.available() = canPlay() && locationType != LocationType.OFFLINE &&
	locationType != LocationType.VIRTUAL && (mediaSourceCount ?: mediaSources?.size ?: 1) > 0

internal fun BaseItemDto.canResumeDirectly(nextUp: Boolean = false) =
	(type == BaseItemKind.MOVIE || type == BaseItemKind.EPISODE) &&
	(canResume || nextUp && type == BaseItemKind.EPISODE && userData?.played != true) &&
	available() && (mediaSourceCount ?: mediaSources?.size ?: 1) == 1

internal class ContinueCard(val title: BaseItemDto) : BaseItemDtoBaseRowItem(title, staticHeight = true) {
	val nextUp = title.type == BaseItemKind.EPISODE && !title.canResume
}

// Jellyfin sorts each feed by viewing recency. Pick the most recent unfinished episode first.
// Hide *after* deduplication so removing it never exposes an older episode of the same show.
internal fun continueWatching(
	progress: List<BaseItemDto>, nextUp: List<BaseItemDto>,
	completed: List<BaseItemDto> = emptyList(), hidden: Set<String> = emptySet(),
	previous: List<UUID> = emptyList(),
): List<BaseItemDto> {
	val latest = completed.filter { it.seriesId != null }.distinctBy { it.seriesId }.associateBy { it.seriesId }
	val started = progress.filter {
		val position = it.userData?.playbackPositionTicks ?: 0L
		it.available() && position > 0L && position < (it.runTimeTicks?.takeIf { duration -> duration > 0L } ?: Long.MAX_VALUE)
	}
	val waiting = nextUp.filter {
		it.type == BaseItemKind.EPISODE && it.seriesId != null && !it.canResume && it.userData?.played != true &&
			it.available() && latest[it.seriesId]?.id != it.id && episodeGap(latest[it.seriesId], it) == null
	}
	// Preserve each visible story's slot on refresh, including the transition to the next episode.
	val rank = previous.withIndex().associate { it.value to it.index }
	return continueTitles(started + waiting).filterNot { it.resumeKey in hidden }
		.sortedWith(compareBy<BaseItemDto> { rank[it.storyId] ?: Int.MAX_VALUE }
			.thenByDescending { if (it.canResume) it.userData?.lastPlayedDate else latest[it.seriesId]?.userData?.lastPlayedDate })
}

internal class HomeResumeAdapter(
	context: Context, def: BrowseRowDef, presenter: CardPresenter, private val rows: MutableObjectAdapter<Row>,
	private val progress: Boolean, private val nextUp: GetNextUpRequest?,
) : ItemRowAdapter(
	context, def.resumeQuery.copy(fields = def.resumeQuery.fields.orEmpty() + ItemFields.MEDIA_SOURCE_COUNT + ItemFields.PROVIDER_IDS),
	def.chunkSize, def.preferParentThumb, def.isStaticHeight, presenter, rows,
) {
	private val profile = SilkfinPrefs.current()
	private val prefs = SilkfinPrefs.store(context)
	private val hidden get() = prefs.getStringSet("hiddenResume", emptySet()).orEmpty()
	private val empty = context.getString(R.string.lbl_empty)
	private var position = rows.size()
	private var generation = 0
	private lateinit var shelf: ListRow
	var onRefresh: () -> Unit = {}

	override fun setRow(row: ListRow) {
		super.setRow(row)
		shelf = row
	}

	// An unavailable optional feed must not take away the user's existing resume points.
	private suspend fun optional(block: suspend () -> List<BaseItemDto>): List<BaseItemDto> = try {
		withTimeoutOrNull(2500L) { block() }.orEmpty()
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (error: Exception) {
		Timber.w("Continue Watching feed unavailable (%s)", error.javaClass.simpleName)
		emptyList()
	}

	suspend fun load(api: ApiClient, query: GetResumeItemsRequest) {
		if (profile == null || profile != SilkfinPrefs.current()) return
		val request = ++generation
		val (started, waiting, history) = withContext(Dispatchers.IO) {
			val next = async { optional { nextUp?.let { api.tvShowsApi.getNextUp(it).content.items }.orEmpty() } }
			val completed = async {
				if (nextUp == null) emptyList() else optional {
					// Check for missing episodes or seasons with one bounded query for the entire shelf.
					api.itemsApi.getItems(
						recursive = true, includeItemTypes = setOf(BaseItemKind.EPISODE), isPlayed = true,
						sortBy = setOf(ItemSortBy.DATE_PLAYED), sortOrder = setOf(SortOrder.DESCENDING),
						limit = 100, enableImages = false, enableTotalRecordCount = false,
					).content.items
				}
			}
			val resume = if (progress) api.itemsApi.getResumeItems(query).content.items else emptyList()
			Triple(resume, next.await(), completed.await())
		}
		if (request != generation || profile != SilkfinPrefs.current()) return
		val previous = mapNotNull { (it as? ContinueCard)?.title?.storyId }
		val cards = continueWatching(started, waiting, history, hidden, previous).map(::ContinueCard)
		replaceAll(cards, areItemsTheSame = { a, b ->
			a is ContinueCard && b is ContinueCard && a.title.storyId == b.title.storyId
		})
		totalItems = cards.size
		itemsLoaded = cards.size
		val index = rows.indexOf(shelf)
		if (cards.isEmpty() && index >= 0) {
			position = index
			removeRow()
		} else if (cards.isNotEmpty() && index < 0) {
			val placeholder = rows.filterIsInstance<ListRow>().firstOrNull { it.headerItem?.name == empty }
			rows.add(position.coerceAtMost(rows.size()), shelf)
			if (placeholder != null) rows.remove(placeholder)
		}
		onRefresh()
	}

	fun dismiss(item: BaseItemDto, hide: Boolean) {
		if (profile != SilkfinPrefs.current()) return
		if (!hide) {
			// Mark watched can advance a series. Resolve the successor from Jellyfin in place.
			Retrieve()
			return
		}
		val keep = hidden.filterNot { it.startsWith("${item.id}/") }
		prefs.edit().putStringSet("hiddenResume", keep.toSet() + item.resumeKey).apply()
		val card = firstOrNull { (it as? ContinueCard)?.title?.id == item.id } ?: return
		if (size() == 1) {
			position = rows.indexOf(shelf).coerceAtLeast(0)
			removeRow()
		}
		remove(card)
		totalItems = size()
		itemsLoaded = size()
	}
}
