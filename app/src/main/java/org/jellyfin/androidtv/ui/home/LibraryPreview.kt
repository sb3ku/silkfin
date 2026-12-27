package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val LIBRARY_PAGE_SIZE = 40

internal fun BaseItemDto.videoLibraryRequest(sort: ItemSortBy) = GetItemsRequest(
	fields = ItemRepository.browseFields + ItemFields.PROVIDER_IDS,
	includeItemTypes = setOf(if (collectionType == CollectionType.MOVIES) BaseItemKind.MOVIE else BaseItemKind.SERIES),
	parentId = id, recursive = true, imageTypeLimit = 1,
	sortBy = setOf(sort),
	sortOrder = setOf(if (sort == ItemSortBy.SORT_NAME) SortOrder.ASCENDING else SortOrder.DESCENDING),
	startIndex = 0, limit = LIBRARY_PAGE_SIZE, enableTotalRecordCount = true,
)

internal suspend fun ApiClient.loadLibraryPreview(library: BaseItemDto): LibraryPreview {
	require(library.collectionType == CollectionType.MOVIES || library.collectionType == CollectionType.TVSHOWS)
	val profile = checkNotNull(SilkfinPrefs.current())
	val request = library.videoLibraryRequest(ItemSortBy.DATE_CREATED)
	val page = itemsApi.getItems(request).content
	check(SilkfinPrefs.current() == profile)
	return LibraryPreview(request, profile, page)
}

// This is scoped to one preview, not a second image cache. A new DTO (including
// a metadata refresh with the same id) must go through the normal presenter.
internal class PreviewPosters<T : Any>(titles: List<BaseItemDto>) {
	private val images = java.util.IdentityHashMap<BaseItemDto, T?>().apply {
		for (title in titles) put(title, null)
	}
	private var accepting = true

	// The first highlight is part of the shelf entrance. Don't run an image
	// zoom on top of it. Later moves with the remote still animate normally.
	private var receivedFocus = false
	fun animateFocus(focused: Boolean): Boolean {
		if (!focused || receivedFocus) return true
		receivedFocus = true
		return false
	}

	fun put(item: BaseItemDto, image: T) {
		if (accepting && images.containsKey(item)) images[item] = image
	}

	operator fun get(item: BaseItemDto?) = images[item]
	fun seal() { accepting = false }
	fun clear() { seal(); images.clear() }
}

// The rail shows one poster per title. Keep all editions and the server count for paging.
internal class LibraryPreview(
	private val request: GetItemsRequest,
	private val profile: String,
	page: BaseItemDtoQueryResult,
	private val loaded: TimeMark = TimeSource.Monotonic.markNow(),
) {
	val titles = cinemaGroups(page.items).take(7).map { it.first() }
	val posters = PreviewPosters<android.graphics.Bitmap>(titles)
	private var firstPage: BaseItemDtoQueryResult? = page

	fun freshFor(currentProfile: String?) = profile == currentProfile && loaded.elapsedNow() < 5.seconds

	fun take(query: GetItemsRequest, currentProfile: String?): BaseItemDtoQueryResult? {
		val page = firstPage ?: return null
		firstPage = null
		posters.seal()
		return page.takeIf {
			freshFor(currentProfile) && request == query &&
				it.startIndex == 0 && it.items.isNotEmpty() && it.totalRecordCount >= it.items.size
		}.also { if (it == null) posters.clear() }
	}
}
