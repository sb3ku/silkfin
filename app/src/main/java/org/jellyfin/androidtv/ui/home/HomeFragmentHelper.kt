// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.home

import android.content.Context
import java.time.LocalDateTime
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest

class HomeFragmentHelper(
	private val context: Context,
	private val userRepository: UserRepository,
	private val userPreferences: UserPreferences,
) {
	fun libraryRows(view: BaseItemDto, name: String): List<HomeFragmentRow> {
		if (view.collectionType == CollectionType.MUSIC) {
			return listOf(
				"Recently played" to (BaseItemKind.AUDIO to ItemSortBy.DATE_PLAYED),
				"Albums" to (BaseItemKind.MUSIC_ALBUM to ItemSortBy.SORT_NAME),
				"Recently added" to (BaseItemKind.AUDIO to ItemSortBy.DATE_CREATED),
				"Playlists" to (BaseItemKind.PLAYLIST to ItemSortBy.SORT_NAME),
			).map { (heading, spec) ->
				val (type, sort) = spec
				val request = GetItemsRequest(
					fields = ItemRepository.browseFields, includeItemTypes = setOf(type), parentId = view.id,
					recursive = true, imageTypeLimit = 1, isPlayed = true.takeIf { sort == ItemSortBy.DATE_PLAYED },
					sortBy = setOf(sort), sortOrder = setOf(if (sort == ItemSortBy.SORT_NAME) SortOrder.ASCENDING else SortOrder.DESCENDING),
				)
				HomeFragmentBrowseRowDefRow(BrowseRowDef(heading, request, 40, arrayOf(ChangeTriggerType.MusicPlayback, ChangeTriggerType.LibraryUpdated)))
			}
		}
		val type = if (view.collectionType == CollectionType.MOVIES) BaseItemKind.MOVIE else BaseItemKind.SERIES
		val headings = listOf(
			"New in $name" to ItemSortBy.DATE_CREATED,
			"$name  ·  A–Z" to ItemSortBy.SORT_NAME,
			"Top rated" to ItemSortBy.COMMUNITY_RATING,
		)
		return headings.map { (heading, sort) ->
			val request = GetItemsRequest(
				fields = ItemRepository.browseFields + ItemFields.PROVIDER_IDS,
				includeItemTypes = setOf(type),
				parentId = view.id,
				recursive = true,
				imageTypeLimit = 1,
				sortBy = setOf(sort),
				sortOrder = setOf(if (sort == ItemSortBy.SORT_NAME) SortOrder.ASCENDING else SortOrder.DESCENDING),
			)
			HomeFragmentBrowseRowDefRow(BrowseRowDef(heading, request, 40, arrayOf(ChangeTriggerType.LibraryUpdated)))
		}
	}

	fun browseVideos(genre: String?, favorites: Boolean): List<HomeFragmentRow> {
		val categories = buildList {
			if (genre != null) add("Recently added" to setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES))
			add("Movies" to setOf(BaseItemKind.MOVIE))
			add("TV Shows" to setOf(BaseItemKind.SERIES))
			if (favorites) {
				add("Episodes" to setOf(BaseItemKind.EPISODE))
				add("Seasons" to setOf(BaseItemKind.SEASON))
				add("People" to setOf(BaseItemKind.PERSON))
				add("Music" to setOf(BaseItemKind.MUSIC_ALBUM, BaseItemKind.AUDIO, BaseItemKind.MUSIC_ARTIST))
			}
		}
		return categories.map { (name, types) ->
			val request = GetItemsRequest(
				fields = ItemRepository.browseFields + ItemFields.PROVIDER_IDS,
				includeItemTypes = types,
				recursive = true,
				imageTypeLimit = 1,
				genres = genre?.let { setOf(it) },
				isFavorite = true.takeIf { favorites },
				sortBy = setOf(if (genre != null && types.size > 1) ItemSortBy.DATE_CREATED else ItemSortBy.SORT_NAME),
				sortOrder = setOf(if (genre != null && types.size > 1) SortOrder.DESCENDING else SortOrder.ASCENDING),
			)
			HomeFragmentBrowseRowDefRow(BrowseRowDef("${genre ?: "Favorites"}  ·  $name", request, 40, arrayOf(ChangeTriggerType.LibraryUpdated, ChangeTriggerType.FavoriteUpdate)))
		}
	}

	fun loadRecentlyAdded(userViews: Collection<BaseItemDto>): HomeFragmentRow {
		return HomeFragmentLatestRow(userRepository, userViews)
	}

	private fun loadResume(
		title: String, includeMediaTypes: Collection<MediaType>,
		progress: Boolean = true, nextUp: GetNextUpRequest? = null,
	): HomeFragmentRow {
		val query = GetResumeItemsRequest(
			limit = ITEM_LIMIT_RESUME,
			fields = ItemRepository.browseFields,
			imageTypeLimit = 1,
			enableTotalRecordCount = false,
			mediaTypes = includeMediaTypes,
			excludeItemTypes = setOf(BaseItemKind.AUDIO_BOOK),
		)

		return HomeFragmentBrowseRowDefRow(
			BrowseRowDef(title, query, 0, false, true, arrayOf(ChangeTriggerType.TvPlayback, ChangeTriggerType.MoviePlayback)),
			progress, nextUp,
		)
	}

	fun loadResumeVideo(sections: List<HomeSectionType>): HomeFragmentRow {
		return loadResume(
			CONTINUE, listOf(MediaType.VIDEO), progress = HomeSectionType.RESUME in sections,
			nextUp = if (HomeSectionType.NEXT_UP in sections) nextUpQuery() else null,
		)
	}

	fun loadResumeAudio(): HomeFragmentRow {
		return loadResume(context.getString(R.string.continue_listening), listOf(MediaType.AUDIO))
	}

	fun loadLatestLiveTvRecordings(): HomeFragmentRow {
		val query = GetRecordingsRequest(
			fields = ItemRepository.itemFields,
			enableImages = true,
			limit = ITEM_LIMIT_RECORDINGS
		)

		return HomeFragmentBrowseRowDefRow(BrowseRowDef(context.getString(R.string.lbl_recordings), query))
	}

	private fun nextUpQuery(): GetNextUpRequest {
		val maxDays = userPreferences[UserPreferences.homeNextUpMaxDays]
		val nextUpDateCutoff = maxDays.takeIf { it > 0 }?.let { LocalDateTime.now().minusDays(it.toLong()) }

		return GetNextUpRequest(
			imageTypeLimit = 1,
			limit = ITEM_LIMIT_NEXT_UP,
			enableResumable = false,
			fields = ItemRepository.browseFields + ItemFields.MEDIA_SOURCE_COUNT,
			nextUpDateCutoff = nextUpDateCutoff,
		)
	}

	fun loadOnNow(): HomeFragmentRow {
		val query = GetRecommendedProgramsRequest(
			isAiring = true,
			fields = ItemRepository.itemFields,
			imageTypeLimit = 1,
			enableTotalRecordCount = false,
			limit = ITEM_LIMIT_ON_NOW
		)

		return HomeFragmentBrowseRowDefRow(BrowseRowDef(context.getString(R.string.lbl_on_now), query))
	}

	companion object {
		// Maximum amount of items loaded for a row
		private const val ITEM_LIMIT_RESUME = 50
		private const val ITEM_LIMIT_RECORDINGS = 40
		private const val ITEM_LIMIT_NEXT_UP = 50
		private const val ITEM_LIMIT_ON_NOW = 20
	}
}
