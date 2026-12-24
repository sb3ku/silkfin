package org.jellyfin.androidtv.ui.itemdetail

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.requests.RequestTitle
import org.jellyfin.androidtv.ui.requests.RequestsClient
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun BaseItemDto.tmdbNumber() = providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }
	?.value?.toIntOrNull()?.takeIf { it > 0 }

internal data class CollectionEntry(val local: BaseItemDto? = null, val remote: RequestTitle? = null) {
	init { require((local == null) != (remote == null)) }
	val key = local?.id?.toString() ?: "tmdb-${remote!!.tmdbId}"
	val date = local?.premiereDate?.toLocalDate() ?: remote?.releaseDate
	val year = date?.year ?: local?.productionYear ?: remote?.year
	val title = local?.name ?: remote?.title.orEmpty()

	fun availability(today: LocalDate): String? {
		val movie = remote ?: return local?.viewingHistory()
		if (movie.status.isNotBlank() && movie.status != "Deleted") return movie.status
		val days = date?.let { ChronoUnit.DAYS.between(today, it) } ?: -1
		return when {
			days > 1 -> "Opens in $days days"
			days == 1L -> "Opens tomorrow"
			days == 0L -> "Opens today"
			else -> "Missing"
		}
	}
}

// A chronology must cover the whole shelf. Prefer an explicit Jellyfin tag on
// every member. For known sagas, use the film's title and release year together.
private val storyTag = Regex("""Story order:\s*(\d{1,5})""", RegexOption.IGNORE_CASE)
private val middleEarthOrder = listOf(2024, 2012, 2013, 2014, 2001, 2002, 2003)
private val skywalkerOrder = listOf(1999, 2002, 2005, 2018, 2016, 1977, 1980, 1983, 2015, 2017, 2019)

internal fun List<CollectionEntry>.chronology(): List<CollectionEntry>? {
	if (size < 2) return null
	val tags = map { entry -> entry.local?.tags.orEmpty().mapNotNull { tag ->
		storyTag.matchEntire(tag.trim())?.groupValues?.get(1)?.toIntOrNull()
	}.singleOrNull() }
	if (tags.none { it == null } && tags.distinct().size == size) return zip(tags).sortedBy { it.second }.map { it.first }
	fun CollectionEntry.matches(test: (String) -> Boolean) = listOfNotNull(title, local?.originalTitle).any(test)
	val sequence = when {
		all { it.matches { name -> name.startsWith("The Lord of the Rings:", true) || name.startsWith("The Hobbit:", true) } } -> middleEarthOrder
		all { it.matches { name -> name.contains("Star Wars", true) || name in setOf("The Empire Strikes Back", "Return of the Jedi") } } -> skywalkerOrder
		else -> return null
	}
	if (map { it.year }.distinct().size != size || any { it.year !in sequence }) return null
	return sortedBy { sequence.indexOf(it.year ?: 0) }
}

internal fun Franchise.releaseOrder() = (releases.map { CollectionEntry(local = it) } +
	missing.map { CollectionEntry(remote = it) }).sortedWith(compareBy(
	{ it.year ?: Int.MAX_VALUE }, { it.date?.dayOfYear ?: Int.MAX_VALUE }, { it.title },
))

private fun RequestTitle.matches(movie: BaseItemDto) =
	movie.type == BaseItemKind.MOVIE && movie.tmdbNumber() == tmdbId && year != null &&
		(movie.productionYear ?: movie.premiereDate?.year) == year

internal fun List<RequestTitle>.verifiedCollection(anchor: BaseItemDto): List<RequestTitle> {
	val titles = filter { it.type == "movie" && it.id == null && it.tmdbId > 0 && it.year != null && it.title.isNotBlank() }
		.distinctBy { it.tmdbId }
	return titles.takeIf { it.size > 1 && it.any { movie -> movie.matches(anchor) } }.orEmpty()
}

internal fun List<RequestTitle>.missingFrom(library: List<BaseItemDto>) = filter { movie ->
	movie.status != "Available" && library.none { local ->
		local.tmdbNumber() == movie.tmdbId ||
			(local.productionYear == movie.year && listOfNotNull(local.name, local.originalTitle).any { it.equals(movie.title, true) })
	}
}

// Companion data can add verified entries but never removes a local release.
// A partial result cannot establish that a film is missing.
internal suspend fun ApiClient.completeFranchise(
	anchor: BaseItemDto,
	local: Franchise?,
	client: RequestsClient?,
): Franchise? {
	if (client?.libraryTools != true || anchor.type != BaseItemKind.MOVIE || anchor.tmdbNumber() == null) return local
	return try {
		withTimeoutOrNull(5500L) {
			val members = local?.releases ?: listOf(anchor)
			val seeds = if (local?.title == "Middle-earth") members.filter { it.tmdbNumber() != null }
				.distinctBy { (it.productionYear ?: 0) in 2012..2014 }.take(2) else listOf(anchor)
			val catalog = seeds.flatMap { film -> client.collection(requireNotNull(film.tmdbNumber())).verifiedCollection(film) }
				.distinctBy { it.tmdbId }
			if (catalog.isEmpty()) return@withTimeoutOrNull local
			val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
				itemsApi.getItems(
					years = catalog.mapNotNull { it.year }.distinct(), recursive = true, collapseBoxSetItems = false,
					includeItemTypes = setOf(BaseItemKind.MOVIE), imageTypeLimit = 1, enableUserData = true,
					fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE, ItemFields.TAGS),
					limit = 500, enableTotalRecordCount = true,
				).content
			}
			if (found.totalRecordCount > found.items.size) return@withTimeoutOrNull local
			val available = found.items.filter { movie -> catalog.any { it.matches(movie) } }
			val owned = collectionReleases(anchor.id, (members + available).distinctBy { it.id }).ifEmpty { members }
			val missing = catalog.missingFrom(found.items + members)
			if (owned.size + missing.size < 2) return@withTimeoutOrNull local
			Franchise(local?.title ?: catalog.first().collectionName ?: "Movie collection", owned, missing)
		} ?: local
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (_: Exception) { local }
}
