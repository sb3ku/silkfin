package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.ui.input.key.Key
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class RailNavigationTests : FunSpec({
	val movieView = BaseItemDto(id = UUID.randomUUID(), name = "Movies", type = BaseItemKind.USER_VIEW)
	val movies = RailTarget(CinemaPage.Library, movieView)
	test("Only the selected shelf can finish the preview, even if an old screen reports ready late") {
		val handoff = RailHandoff()
		val id = movieView.id.toString()
		val frame = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		handoff.show(frame)
		handoff.arrived(CinemaPage.Library, UUID.randomUUID().toString(), null)
		handoff.arrived(CinemaPage.Home, null, null)
		frame.ready shouldBe false
		handoff.arrived(CinemaPage.Library, id, null)
		frame.ready shouldBe true
		val newer = RailFrame(RailTarget(CinemaPage.Genres), "Drama", emptyList(), emptyList())
		handoff.show(newer)
		handoff.dismiss(frame)
		handoff.arrived(CinemaPage.Genres, null, "Comedy")
		newer.ready shouldBe false
		handoff.current shouldBe newer
		handoff.arrived(CinemaPage.Genres, null, "Drama")
		newer.ready shouldBe true
		handoff.dismiss()
		handoff.current shouldBe null
	}
	test("Right invokes the highlighted action once and leaves other keys to normal navigation") {
		var entries = 0
		fun press(key: Key, down: Boolean = true, repeats: Int = 0) = railRight(key, down, repeats) { entries++ }
		press(Key.DirectionUp) shouldBe false
		press(Key.DirectionDown) shouldBe false
		press(Key.DirectionCenter) shouldBe false
		press(Key.Back) shouldBe false
		entries shouldBe 0
		press(Key.DirectionRight) shouldBe true
		press(Key.DirectionRight, repeats = 1) shouldBe true
		press(Key.DirectionRight, down = false) shouldBe true
		entries shouldBe 1
	}
	test("The sidebar previews a different library even when both use the same screen") {
		val shows = UUID.randomUUID().toString()
		movies.needsPreview(CinemaPage.Library, shows) shouldBe true
		movies.needsPreview(CinemaPage.Library, movieView.id.toString()) shouldBe false
		movies.needsPreview(CinemaPage.Requests, null) shouldBe true
		RailTarget(CinemaPage.Home).needsPreview(CinemaPage.Library, shows) shouldBe true
		RailTarget(CinemaPage.Search).needsPreview(CinemaPage.Search, null) shouldBe false
	}
})
