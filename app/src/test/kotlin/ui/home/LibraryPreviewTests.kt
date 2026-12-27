package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class LibraryPreviewTests : FunSpec({
	val movies = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.USER_VIEW, collectionType = CollectionType.MOVIES)
	val request = movies.videoLibraryRequest(ItemSortBy.DATE_CREATED)
	val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, productionYear = 2024, providerIds = mapOf("Tmdb" to "42"))
	val editions = listOf(movie, movie.copy(id = UUID.randomUUID()))
	val others = List(38) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE) }
	val page = BaseItemDtoQueryResult(items = editions + others, totalRecordCount = 83, startIndex = 0)

	test("The rail groups seven titles but the first row gets every edition and the original count once") {
		val preview = LibraryPreview(request, "server/user", page)
		preview.titles shouldBe listOf(movie) + others.take(6)
		preview.take(movies.videoLibraryRequest(ItemSortBy.DATE_CREATED), "server/user") shouldBe page
		preview.take(request, "server/user") shouldBe null
	}

	test("Another profile, library, sort or page always requests fresh data") {
		fun preview() = LibraryPreview(request, "server/user", page)
		preview().take(request, null) shouldBe null
		preview().take(request, "server/other") shouldBe null
		preview().take(request, "other/user") shouldBe null
		preview().take(request.copy(parentId = UUID.randomUUID()), "server/user") shouldBe null
		preview().take(movies.videoLibraryRequest(ItemSortBy.SORT_NAME), "server/user") shouldBe null
		preview().take(request.copy(startIndex = 40), "server/user") shouldBe null
		preview().take(request.copy(limit = 20), "server/user") shouldBe null
	}

	test("TV shows use their own query and the preview expires after five seconds") {
		val tv = movies.copy(collectionType = CollectionType.TVSHOWS).videoLibraryRequest(ItemSortBy.DATE_CREATED)
		val clock = TestTimeSource()
		val shows = page.copy(items = others.map { it.copy(type = BaseItemKind.SERIES) }, totalRecordCount = others.size)
		fun preview() = LibraryPreview(tv, "server/user", shows, clock.markNow())
		preview().take(request, "server/user") shouldBe null
		preview().take(tv, "server/user") shouldBe shows
		val stale = preview()
		clock += 5.seconds
		stale.take(tv, "server/user") shouldBe null
	}

	test("Decoded posters belong only to the exact visible edition, never a later refresh") {
		val posters = PreviewPosters<String>(listOf(movie))
		posters.put(movie, "visible")
		posters.put(editions.last(), "other")
		posters[movie] shouldBe "visible"
		posters[editions.last()] shouldBe null
		posters[movie.copy()] shouldBe null
		posters.seal()
		posters.put(movie, "changed")
		posters[movie] shouldBe "visible"
		posters.clear()
		posters.put(movie, "late result")
		posters[movie] shouldBe null
	}

	test("First poster enters already focused, then remote focus changes animate") {
		val posters = PreviewPosters<String>(listOf(movie))
		posters.put(movie, "visible")
		posters.seal()
		posters.animateFocus(true) shouldBe false
		posters.animateFocus(false) shouldBe true
		posters.animateFocus(true) shouldBe true
	}

	test("Empty and incomplete responses cannot seed a live row") {
		fun take(result: BaseItemDtoQueryResult) = LibraryPreview(request, "server/user", result).take(request, "server/user")
		take(page.copy(items = emptyList(), totalRecordCount = 0)) shouldBe null
		take(page.copy(totalRecordCount = 0)) shouldBe null
		take(page.copy(startIndex = 40)) shouldBe null
	}
})
