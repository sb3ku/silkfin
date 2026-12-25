package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.settings.sidebar
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class Silkfin21Tests : FunSpec({
	fun film(title: String, genre: String, length: Int = 88) = BaseItemDto(
		id = UUID.randomUUID(), name = title, genres = listOf(genre), type = BaseItemKind.MOVIE,
		runTimeTicks = length * 600_000_000L,
	)
	val adventure = film("Expedition", "Adventure")
	val comedy = film("Sunday", "Comedy")
	val fantasy = film("Clouds", "Fantasy")
	val library = listOf(adventure, comedy, fantasy)

	test("Recent order is preserved after pinning, dismissing and deduplicating titles") {
		featureCandidates(library + adventure, listOf(fantasy), setOf(comedy.id.toString()), 1) shouldBe
			listOf(fantasy, adventure)
	}
	test("Mood and available time both restrict the pick") {
		tonightPicks(library + film("Epic", "Fantasy", 141), emptyList(), emptyMap(),
			setOf(adventure.id.toString()), "Epic", 90) shouldBe listOf(fantasy)
	}
	test("Recent viewing and ratings favor matching genres over unrelated options") {
		tonightPicks(library, listOf(film("Previous", "Comedy")), emptyMap(), emptySet(), null, null).first() shouldBe comedy
		tonightPicks(library, emptyList(), mapOf(fantasy.id to 5), emptySet(), null, null).first() shouldBe fantasy
	}
	test("Dismissed and low-rated titles do not return through another recommendation shelf") {
		recommendations(library, emptyList(), 28, scores = mapOf(adventure.id to 2),
			ignored = setOf(comedy.id.toString())).flatMap { it.second }.distinct() shouldBe listOf(fantasy)
	}
	test("List names preserve navigation and reject blank or ambiguous titles") {
		validListName("   ", emptyList()) shouldBe false
		validListName("history", emptyList()) shouldBe false
		validListName("  WEEKEND", listOf("Weekend")) shouldBe false
		validListName("Sunday films", emptyList()) shouldBe true
	}
	test("Sidebar order and visibility survive serialization without losing newly introduced destinations") {
		val layout = sidebar("Favorites|-Search|Genres|Unknown")
		layout.order.first() shouldBe "Favorites"
		layout.hidden shouldBe setOf("Search")
		layout.order.contains("My library") shouldBe true
		sidebar(layout.encode()) shouldBe layout
	}
	test("The default sidebar keeps search, discovery, video libraries and personal lists one click away") {
		val layout = sidebar(null)
		layout.order - layout.hidden shouldBe listOf("Search", "Discover", "Libraries", "My library")
		layout.hidden shouldBe setOf("Genres", "Favorites", "Surprise Me", "Other libraries")
		sidebar(layout.encode()) shouldBe layout
	}
	test("Separating video libraries keeps older profiles' library order and visibility") {
		val visible = sidebar("Favorites|Libraries|-Discover|Search|My library|Genres|Surprise Me")
		visible.order.take(3) shouldBe listOf("Favorites", "Libraries", "Other libraries")
		visible.hidden shouldBe setOf("Discover")
		val hidden = sidebar("Favorites|-Libraries|Search|My library|Genres|Surprise Me|Discover")
		hidden.hidden shouldBe setOf("Libraries", "Other libraries")
		sidebar(hidden.encode()) shouldBe hidden
	}
})
