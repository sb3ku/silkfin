package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.androidtv.ui.shared.toolbar.genreNames
import org.jellyfin.androidtv.ui.shared.toolbar.libraryTitle
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID
import org.jellyfin.androidtv.constant.ImageType as CardImage

class CinemaShelfTests : FunSpec({
	val movie = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.MOVIE,
		imageTags = mapOf(ImageType.PRIMARY to "poster"),
		backdropImageTags = listOf("still"),
	)

	test("Continue watching prefers a landscape thumbnail when one exists") {
		val item = movie.copy(imageTags = mapOf(ImageType.THUMB to "wide"))
		BaseItemDtoBaseRowItem(item).getImage(CardImage.THUMB)?.tag shouldBe "wide"
	}

	test("A movie still fills a missing thumbnail without replacing the poster") {
		val row = BaseItemDtoBaseRowItem(movie)
		row.getImage(CardImage.THUMB)?.tag shouldBe "still"
		row.getImage(CardImage.POSTER)?.tag shouldBe "poster"
	}

	test("Missing artwork falls back to the poster or the built-in placeholder") {
		val item = movie.copy(backdropImageTags = emptyList())
		BaseItemDtoBaseRowItem(item).getImage(CardImage.THUMB)?.tag shouldBe "poster"
		BaseItemDtoBaseRowItem(item.copy(imageTags = emptyMap())).getImage(CardImage.THUMB) shouldBe null
	}

	test("Hero title uses the series logo only for episodes or seasons") {
		val parent = movie.copy(parentLogoItemId = UUID.randomUUID(), parentLogoImageTag = "series")
		parent.cinemaLogo() shouldBe null
		val episode = parent.copy(type = BaseItemKind.EPISODE)
		episode.cinemaLogo()?.tag shouldBe "series"
		episode.copy(imageTags = mapOf(ImageType.LOGO to "own")).cinemaLogo()?.tag shouldBe "own"
	}

	test("Unambiguous library labels use English without collapsing custom libraries") {
		val view = movie.copy(collectionType = CollectionType.MOVIES, name = "Filmy")
		val series = view.copy(collectionType = CollectionType.TVSHOWS, name = "Seriale")
		val other = view.copy(name = "Classics")
		view.libraryTitle(listOf(view, series)) shouldBe "Movies"
		series.libraryTitle(listOf(view, series)) shouldBe "TV Shows"
		other.libraryTitle(listOf(view, other)) shouldBe "Classics"
	}

	test("Runtime uses compact hours and minutes, omitting missing durations") {
		cinemaRuntime(null) shouldBe null
		cinemaRuntime(0) shouldBe null
		cinemaRuntime(44) shouldBe "44m"
		cinemaRuntime(120) shouldBe "2h"
		cinemaRuntime(135) shouldBe "2h 15m"
	}

	test("The genre drawer skips blanks, folds duplicates and keeps original Jellyfin genre names") {
		genreNames(listOf("Sci-Fi & Fantasy", "Action", "action", "Drama", null, "   ")) shouldBe
			listOf("Action", "Drama", "Sci-Fi & Fantasy")
		genreNames(listOf(null, "")) shouldBe emptyList<String>()
	}
})
