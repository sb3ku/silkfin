package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.shared.toolbar.greeting
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class CinemaPicksTests : FunSpec({
	fun movie(name: String, genre: String) = BaseItemDto(
		id = UUID.randomUUID(), name = name, genres = listOf(genre), type = BaseItemKind.MOVIE,
	)
	val show = movie("Mystery", "Drama").copy(type = BaseItemKind.SERIES)
	val episode = show.copy(type = BaseItemKind.EPISODE, id = UUID.randomUUID(), seriesId = show.id)
	val film = movie("Film", "Thriller")

	test("Continue watching keeps the latest episode and leaves unrelated items alone") {
		val unknown = episode.copy(id = UUID.randomUUID(), seriesId = null)
		val other = unknown.copy(id = UUID.randomUUID())
		continueTitles(listOf(episode, film, episode.copy(id = UUID.randomUUID()), unknown, other)) shouldBe listOf(episode, film, unknown, other)
	}
	test("A series can seed recommendations without reappearing, and suggestions use separate shelves") {
		val similar = movie("Another", "Drama")
		val rows = recommendations(listOf(show, film, similar, movie("Unrelated", "History")), listOf(episode), 1)
		rows.map { it.first } shouldBe listOf("Tonight’s Picks", "Because You Watched Mystery")
		rows.last().second shouldBe listOf(similar)
		rows.first().second.contains(film) shouldBe true
		rows.first().second.any { it == similar || it == show } shouldBe false
	}
	test("No false personalized label for an empty history or a tiny library") {
		recommendations(listOf(film), emptyList(), 1) shouldBe listOf("Tonight’s Picks" to listOf(film))
		recommendations(listOf(film), listOf(film), 1).isEmpty() shouldBe true
	}
	test("Older unfinished series are excluded even after a long binge") {
		recommendations(listOf(show, film), emptyList(), 1, listOf(episode)) shouldBe listOf("Tonight’s Picks" to listOf(film))
	}
	test("A professional title is not the end of the synopsis") {
		val preview = movieIntro(null, null, "Turk's competitiveness is starting to annoy J.D. and Dr. Cox when he visits the hospital with his colleagues.")
		preview.contains("Dr. Cox") shouldBe true
	}
	test("Local greetings respect time of day and empty names") {
		greeting("Alice", 8) shouldBe "Good morning, Alice"
		greeting("Pat", 12) shouldBe "Good afternoon, Pat"
		greeting("", 23) shouldBe "Good evening"
	}
})
