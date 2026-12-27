package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.sdk.model.api.*
import java.time.LocalDate
import java.util.UUID

class HomePersonalizationTests : FunSpec({
	val today = LocalDate.of(2026, 12, 24)
	val movie = BaseItemDto(
		id = UUID.randomUUID(), name = "Movie", type = BaseItemKind.MOVIE, runTimeTicks = 90 * 600_000_000L,
	)
	val data = UserItemDataDto(
		playbackPositionTicks = 0L, playCount = 1, isFavorite = false, played = true, key = movie.id.toString(),
		itemId = movie.id, lastPlayedDate = today.minusYears(1).atStartOfDay(),
	)
	val episode = movie.copy(type = BaseItemKind.EPISODE, id = UUID.randomUUID(), seriesId = UUID.randomUUID())

	test("Pins, moving and hiding survive reload, including changes to server sections") {
		val sections = homeSections(listOf(HomeSectionType.RESUME, HomeSectionType.LATEST_MEDIA))
		val edited = HomeLayout(sections).togglePin(REDISCOVER).move("Recently Added", -1).toggleHidden(NEW_EPISODES)
		edited.shelves.take(3) shouldBe listOf(REDISCOVER, "Recently Added", CONTINUE)
		edited.move("Recently Added", -1) shouldBe edited
		HomeLayout.decode(sections, edited.encode()) shouldBe edited
		val changed = HomeLayout.decode(sections - "Recently Added" + "Live TV", edited.encode())
		changed.hidden shouldBe setOf(NEW_EPISODES)
		changed.shelves.take(2) shouldBe listOf(REDISCOVER, CONTINUE)
		changed.shelves.last() shouldBe "Live TV"
	}
	test("The final row cannot be hidden and a pin brings back a hidden row") {
		val layout = HomeLayout(listOf("A", "B")).toggleHidden("B")
		layout.toggleHidden("A") shouldBe layout
		layout.togglePin("B").hidden shouldBe emptySet<String>()
	}
	test("Surprise Me honors the exact minute boundary, watched state and playback restrictions") {
		val catalog = listOf(movie, movie.copy(id = UUID.randomUUID(), runTimeTicks = movie.runTimeTicks!! + 1L),
			movie.copy(id = UUID.randomUUID(), playAccess = PlayAccess.NONE),
			movie.copy(id = UUID.randomUUID(), userData = data),
			movie.copy(id = UUID.randomUUID(), userData = data.copy(played = false, playbackPositionTicks = 8L)),
			movie.copy(id = UUID.randomUUID(), locationType = LocationType.OFFLINE), episode)
		surpriseCandidates(catalog, 90) shouldBe listOf(movie)
		surpriseCandidates(catalog, null) shouldBe catalog.take(2)
	}
	test("Rediscover excludes recent watches and active rewatches") {
		val old = movie.copy(userData = data)
		rediscover(listOf(old, movie.copy(id = UUID.randomUUID(), userData = data.copy(playbackPositionTicks = 9900L)),
			movie.copy(id = UUID.randomUUID(), userData = data.copy(lastPlayedDate = today.minusDays(2).atStartOfDay()))),
			today) shouldBe listOf(old)
	}
	test("New episodes include one unwatched episode per followed series") {
		val catalog = listOf(episode.copy(seriesId = UUID.randomUUID()), episode.copy(userData = data), episode,
			episode.copy(id = UUID.randomUUID()))
		episodePicks(catalog, setOf(episode.seriesId!!)) shouldBe listOf(episode)
	}
	test("Resume suppression expires on playback changes and spoilers never use episode stills") {
		val before = episode.copy(userData = data.copy(played = false, playbackPositionTicks = 100L))
		val after = before.copy(userData = data.copy(played = false, playbackPositionTicks = 200L))
		(before.resumeKey == after.resumeKey) shouldBe false
		val still = before.copy(imageTags = mapOf(ImageType.PRIMARY to "episode"))
		still.cinemaCardImage(landscape = true, hideEpisode = true) shouldBe null
	}
})
