package org.jellyfin.androidtv.ui.itemdetail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.home.cinemaGroups
import org.jellyfin.androidtv.ui.home.isPreviewFor
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.requests.discoveryCollections
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.PlayAccess
import timber.log.Timber
import java.net.URI
import java.util.UUID

fun filmographyRequest(person: UUID, kind: BaseItemKind) = BrowsingUtils.createPersonItemsRequest(person, kind).let {
	it.copy(fields = it.fields.orEmpty() + ItemFields.PEOPLE)
}

internal data class DetailFeature(
	val item: BaseItemDto,
	val title: String,
	val caption: String,
	val number: Int? = null,
	val external: Intent? = null,
	val artwork: BaseItemDto = item,
)

internal fun FullDetailsFragment.openFeature(feature: DetailFeature) {
	if (!isResumed) return
	when {
		feature.number != null -> navigationRepository.value.navigate(Destinations.itemDetails(feature.item.id))
		mBaseItem.playAccess == PlayAccess.NONE -> return
		feature.external != null -> try {
			startActivity(feature.external)
		} catch (_: ActivityNotFoundException) {
			Toast.makeText(requireContext(), R.string.no_player_message, Toast.LENGTH_LONG).show()
		} catch (_: SecurityException) {
			Toast.makeText(requireContext(), R.string.no_player_message, Toast.LENGTH_LONG).show()
		}
		feature.item.canPlay() -> play(listOf(feature.item), 0, false)
	}
}

internal fun isWebTrailer(url: String?): Boolean {
	val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
	return uri.scheme in setOf("https", "http") && !uri.host.isNullOrEmpty() && uri.userInfo == null
}

internal fun BaseItemDto.trailerQueue(clips: List<BaseItemDto>, preview: Boolean): List<BaseItemDto> {
	if (playAccess == PlayAccess.NONE) return emptyList()
	val playable = clips.filter { it.isPreviewFor(this) }.distinctBy { it.id }
	return if (preview) playable.take(1) else playable
}

internal fun BaseItemDto.externalTrailer(context: Context) = TrailerUtils.getExternalTrailerIntent(
	context, copy(remoteTrailers = remoteTrailers.orEmpty().filter { isWebTrailer(it.url) }),
)

fun hasDetailTrailer(context: Context, item: BaseItemDto): Boolean =
	item.playAccess != PlayAccess.NONE && !SilkfinPrefs.hideEpisode(context, item) &&
		((item.localTrailerCount ?: 0) > 0 || (!item.remoteTrailers.isNullOrEmpty() && item.externalTrailer(context) != null))

internal suspend fun ApiClient.detailExtras(context: Context, item: BaseItemDto): List<DetailFeature> {
	if (item.playAccess == PlayAccess.NONE) return emptyList()
	// Keep the other sources usable when the server can't provide one of the lists.
	suspend fun load(fetch: suspend () -> List<BaseItemDto>) = try {
		fetch().filter { it.canPlay() && it.id != item.id }
	} catch (_: ApiClientException) {
		Timber.w("One of the extras lists was unavailable")
		emptyList()
	}
	val trailers = if ((item.localTrailerCount ?: 0) > 0) load { userLibraryApi.getLocalTrailers(item.id).content } else emptyList()
	val specials = if ((item.specialFeatureCount ?: 0) > 0) load { userLibraryApi.getSpecialFeatures(item.id).content } else emptyList()
	return buildList {
		for (clip in (trailers + specials).distinctBy { it.id }) {
			val kind = context.getString(if (clip in trailers) R.string.cinema_local_trailer else R.string.cinema_extra)
			val artwork = clip.takeUnless { it.imageTags.isNullOrEmpty() && it.backdropImageTags.isNullOrEmpty() } ?: item
			add(DetailFeature(clip, clip.name?.takeIf(String::isNotBlank) ?: item.name.orEmpty(), kind, artwork = artwork))
		}
		item.remoteTrailers.orEmpty().filter { isWebTrailer(it.url) }.distinctBy { it.url }.forEachIndexed { index, trailer ->
			val intent = TrailerUtils.getExternalTrailerIntent(context, item.copy(remoteTrailers = listOf(trailer))) ?: return@forEachIndexed
			val name = trailer.name?.takeIf(String::isNotBlank) ?: (context.getString(R.string.cinema_local_trailer) + " " + (index + 1))
			add(DetailFeature(item, name, context.getString(R.string.cinema_remote_trailer), external = intent))
		}
	}
}

// A timeline is release order, not a guess about in-universe chronology. Require
// actual membership by Jellyfin ID before displaying any other part of a collection.
internal fun collectionReleases(current: UUID, members: List<BaseItemDto>): List<BaseItemDto> {
	val titles = members.filter { it.type == BaseItemKind.MOVIE || it.type == BaseItemKind.SERIES }
	if (titles.none { it.id == current }) return emptyList()
	return cinemaGroups(titles).map { versions -> versions.firstOrNull { it.id == current } ?: versions.first() }
		.sortedWith(compareBy({ it.premiereDate?.year ?: it.productionYear ?: Int.MAX_VALUE },
			{ it.premiereDate?.dayOfYear ?: Int.MAX_VALUE }, { it.name }))
		.takeIf { it.size > 1 }.orEmpty()
}

internal fun middleEarthTitles(items: List<BaseItemDto>) =
	discoveryCollections(items).firstOrNull { it.title == "Middle-earth" }?.items.orEmpty()

internal suspend fun ApiClient.detailTimeline(item: BaseItemDto): Franchise? {
	// Reuse Discover’s existing film collection, even on servers without a
	// Box Sets library. Search only for its two series and re-check every hit.
	if (middleEarthTitles(listOf(item)).isNotEmpty()) {
		val films = listOf("Lord of the Rings", "Hobbit").flatMap { title ->
			itemsApi.getItems(
				searchTerm = title, recursive = true, collapseBoxSetItems = false, imageTypeLimit = 1,
				includeItemTypes = setOf(BaseItemKind.MOVIE), fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE, ItemFields.TAGS),
				enableUserData = true,
				limit = 50, enableTotalRecordCount = false,
			).content.items
		}
		val releases = collectionReleases(item.id, middleEarthTitles(films))
		if (releases.isNotEmpty()) return Franchise("Middle-earth", releases)
	}

	val grouped = itemsApi.getItems(
		ids = listOf(item.id), recursive = true, collapseBoxSetItems = true,
		includeItemTypes = setOf(item.type), enableImages = false, enableTotalRecordCount = false,
	).content.items.filter { it.type == BaseItemKind.BOX_SET }
	// Some servers ignore grouping for ID queries. Limit fallback lookups to
	// plausible boxes and verify their contents rather than walking every collection.
	val candidates = grouped.ifEmpty {
		val boxes = itemsApi.getItems(
			includeItemTypes = setOf(BaseItemKind.BOX_SET), recursive = true,
			fields = setOf(ItemFields.PROVIDER_IDS), enableImages = false, enableTotalRecordCount = false,
		).content.items
		val collection = item.providerIds?.get("TmdbCollection")?.takeIf(String::isNotBlank)
		val words = listOfNotNull(item.name, item.originalTitle).flatMap { it.lowercase().split(' ', ':', '-') }
			.filter { it.length >= 3 && it !in setOf("the", "and", "for") }
		boxes.sortedByDescending { box ->
			if (collection != null && box.providerIds?.get("Tmdb") == collection) Int.MAX_VALUE
			else words.count { box.name?.contains(it, true) == true }
		}.filter { box ->
			boxes.size <= 3 || (collection != null && box.providerIds?.get("Tmdb") == collection) ||
				words.any { box.name?.contains(it, true) == true }
		}.take(3)
	}
	for (box in candidates) {
		val members = itemsApi.getItems(
			parentId = box.id, recursive = false, collapseBoxSetItems = false, imageTypeLimit = 1,
			fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE, ItemFields.TAGS), enableUserData = true, enableTotalRecordCount = false,
		).content.items
		val releases = collectionReleases(item.id, members)
		if (releases.isNotEmpty()) return Franchise(box.name?.takeIf(String::isNotBlank) ?: "Collection", releases)
	}
	return null
}
