package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.sdk.model.api.*
import java.time.LocalDateTime
import java.util.UUID

class ContinueWatchingTests : FunSpec({
	val show = UUID.randomUUID()
	fun episode(number: Int, season: Int = 1, ticks: Long = 0L, watched: Boolean = false): BaseItemDto {
		val id = UUID.randomUUID()
		return BaseItemDto(
			id = id, seriesId = show, type = BaseItemKind.EPISODE, indexNumber = number,
			parentIndexNumber = season, runTimeTicks = 1_000L,
			userData = UserItemDataDto(
				playbackPositionTicks = ticks, playCount = if (watched) 1 else 0,
				played = watched, isFavorite = false, key = id.toString(), itemId = id,
				lastPlayedDate = if (watched || ticks > 0) LocalDateTime.of(2026, 12, 1, 12, number) else null,
			),
		)
	}
	val partial = episode(3, ticks = 240)
	val done = episode(3, watched = true)
	val next = episode(4)
	val movie = episode(2, ticks = 400).copy(type = BaseItemKind.MOVIE, seriesId = null, name = "Movie")

	test("Both server slots have a single editable Home shelf, even for an old pinned layout") {
		val sections = homeSections(listOf(HomeSectionType.NEXT_UP, HomeSectionType.RESUME, HomeSectionType.NEXT_UP))
		sections.count { it == CONTINUE } shouldBe 1
		("Up Next" in sections) shouldBe false
		HomeLayout.decode(sections, "+Up Next").pinned shouldBe setOf(CONTINUE)
		HomeLayout.decode(sections, "-Continue Watching|+Up Next").hidden shouldBe setOf(CONTINUE)
	}

	test("Latest partial episode wins over older unfinished entries and Next up") {
		val older = episode(2, ticks = 100)
		continueWatching(listOf(partial, older, movie), listOf(next)) shouldBe listOf(partial, movie)
		ContinueCard(partial).nextUp shouldBe false
	}

	test("A finished episode becomes a fresh Next up in the same slot, even if Jellyfin reports a stale percentage") {
		val stale = next.copy(userData = next.userData!!.copy(playedPercentage = 86.0))
		val previous = listOf(movie.storyId, show)
		continueWatching(listOf(movie, done), listOf(stale), listOf(done), previous = previous) shouldBe listOf(movie, stale)
		ContinueCard(stale).nextUp shouldBe true
		stale.canResumeDirectly() shouldBe false
		stale.canResumeDirectly(nextUp = true) shouldBe true
		stale.copy(mediaSourceCount = 2).canResumeDirectly(nextUp = true) shouldBe false
	}

	test("One title per show with each movie cut retaining its own identity and position") {
		val secondShow = next.copy(id = UUID.randomUUID(), seriesId = UUID.randomUUID())
		val secondCut = movie.copy(id = UUID.randomUUID())
		continueWatching(listOf(movie, secondCut), listOf(next, secondShow, next)) shouldBe listOf(movie, secondCut, next, secondShow)
	}

	test("Removing a show hides its older partials and immediate next episode only for the current profile") {
		val hidden = setOf(partial.resumeKey)
		val progress = listOf(partial, episode(2, ticks = 25))
		continueWatching(progress, listOf(next), hidden = hidden) shouldBe emptyList<BaseItemDto>()
		continueWatching(progress, listOf(next)) shouldBe listOf(partial)
		val resumed = partial.copy(userData = partial.userData!!.copy(playbackPositionTicks = 480))
		continueWatching(listOf(resumed), listOf(next), hidden = hidden) shouldBe listOf(resumed)
		continueWatching(emptyList(), listOf(next), hidden = setOf(next.resumeKey)) shouldBe emptyList<BaseItemDto>()
	}

	test("Missing seasons, unavailable items and completed entries cannot become a Next up shortcut") {
		val missing = listOf(
			episode(1, season = 3), episode(5), episode(2, season = 2), done, next.copy(id = done.id),
			next.copy(locationType = LocationType.OFFLINE), next.copy(locationType = LocationType.VIRTUAL),
			next.copy(playAccess = PlayAccess.NONE), next.copy(isPlaceHolder = true),
			next.copy(mediaSourceCount = 0), next.copy(seriesId = null), partial, movie,
		)
		for (candidate in missing) {
			continueWatching(emptyList(), listOf(candidate), listOf(done)) shouldBe emptyList<BaseItemDto>()
		}
		val premiere = episode(1, season = 2)
		continueWatching(emptyList(), listOf(premiere), listOf(done)) shouldBe listOf(premiere)
		val afterDouble = episode(5)
		continueWatching(emptyList(), listOf(afterDouble), listOf(done.copy(indexNumberEnd = 4))) shouldBe listOf(afterDouble)
	}
})
