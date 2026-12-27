package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.ui.input.key.Key
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.home.LibraryPreview
import org.jellyfin.androidtv.ui.home.videoLibraryRequest
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import kotlin.time.TestTimeSource
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class RailNavigationTests : FunSpec({
	val movieView = BaseItemDto(id = UUID.randomUUID(), name = "Movies", type = BaseItemKind.USER_VIEW, collectionType = CollectionType.MOVIES)
	val movies = RailTarget(CinemaPage.Library, movieView)
	fun preview(clock: TestTimeSource = TestTimeSource()): RailFrame {
		val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)
		val page = BaseItemDtoQueryResult(items = listOf(movie), startIndex = 0, totalRecordCount = 1)
		val preview = LibraryPreview(movieView.videoLibraryRequest(ItemSortBy.DATE_CREATED), "account", page, clock.markNow())
		return RailFrame(movies, null, preview.titles, listOf(movieView), preview)
	}
	test("A full-page preview can only cover its own entry, never a quick change to a different page") {
		val search = RailTarget(CinemaPage.Search)
		val discover = RailTarget(CinemaPage.Requests)
		val handoff = RailHandoff()
		val frame = RailFrame(search, null, null, emptyList())
		handoff.stage(frame)
		handoff.enterPage(frame, discover)
		handoff.current shouldBe null
		handoff.enterPage(null, search)
		handoff.current shouldBe null
		handoff.enterPage(frame, search)
		handoff.unstage(frame)
		handoff.current shouldBe frame
		handoff.arrived(CinemaPage.Requests, null, null)
		frame.ready shouldBe false
		handoff.arrived(CinemaPage.Search, null, null)
		frame.ready shouldBe true
		handoff.clear()
		handoff.enterPage(frame, search)
		handoff.current shouldBe null
	}

	test("An open My Library takes priority over hover delay and returns to the same preview") {
		val personal = RailTarget(CinemaPage.Personal)
		val previous = movies to null
		visiblePreview(previous, true) shouldBe (personal to null)
		visiblePreview(null, true) shouldBe (personal to null)
		visiblePreview(personal to null, false) shouldBe (personal to null)
		visiblePreview(previous, false) shouldBe previous
		visiblePreview(null, false) shouldBe null
	}

	test("The compact menu appears with the matching destination, before its shelf is ready") {
		val handoff = RailHandoff()
		val frame = preview()
		handoff.show(frame, "account")
		handoff.attached(CinemaPage.Search, null, null)
		frame.attached shouldBe false
		handoff.attached(CinemaPage.Library, movieView.id.toString(), null)
		frame.attached shouldBe true
		frame.ready shouldBe false
	}

	test("An expired preview or a different account falls back to a normal reveal") {
		val handoff = RailHandoff()
		val clock = TestTimeSource()
		val old = preview(clock)
		handoff.stage(old)
		clock += 5.seconds
		handoff.show(old, "account")
		handoff.liveShelf shouldBe null
		handoff.clear()
		val fresh = preview()
		handoff.stage(fresh)
		handoff.show(fresh, "other")
		handoff.liveShelf shouldBe null
	}
	test("Only the mounted preview hands motion over to the live shelf") {
		val handoff = RailHandoff()
		val frame = preview()
		handoff.stage(frame)
		handoff.show(frame, "account")
		handoff.unstage(frame)
		handoff.liveShelf shouldBe frame
		handoff.arrived(CinemaPage.Library, movieView.id.toString(), null)
		handoff.liveShelf shouldBe frame
		handoff.dismiss(frame)
		handoff.liveShelf shouldBe null
	}

	test("Quick entry, interruption and profile changes cannot slide an unrelated shelf") {
		val handoff = RailHandoff()
		val frame = preview()
		val other = RailFrame(movies, null, null, listOf(movieView))
		handoff.stage(frame)
		handoff.show(other)
		handoff.liveShelf shouldBe null
		handoff.clear()
		handoff.stage(frame)
		handoff.show(frame, "account")
		handoff.show(other)
		handoff.liveShelf shouldBe null
		handoff.stage(frame)
		handoff.clear()
		handoff.show(frame, "account")
		handoff.liveShelf shouldBe null
	}
	test("A warm preview stays mounted when the originating rail leaves the screen") {
		val handoff = RailHandoff()
		val frame = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		handoff.stage(frame)
		handoff.current shouldBe null
		handoff.overlay shouldBe frame
		handoff.dismiss() // Activity receives the first Right key before the menu.
		handoff.show(frame)
		handoff.unstage(frame)
		handoff.overlay shouldBe frame
		handoff.current shouldBe frame
		handoff.dismiss(frame)
		handoff.overlay shouldBe null
	}
	test("A late disposal cannot clear a newer preview or reveal one after the session ends") {
		val handoff = RailHandoff()
		val old = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		val fresh = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		handoff.stage(old)
		handoff.stage(fresh)
		handoff.unstage(old)
		handoff.overlay shouldBe fresh
		handoff.clear()
		handoff.overlay shouldBe null
		handoff.stage(fresh)
		handoff.show(old)
		handoff.overlay shouldBe old
		handoff.dismiss()
		handoff.overlay shouldBe null
	}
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
	test("Fast Right and OK enter the live selection without carrying a stale preview") {
		val frame = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		frame.forSelection(movies, null, listOf(movieView)) shouldBe frame
		val shows = RailTarget(CinemaPage.Library, movieView.copy(id = UUID.randomUUID()))
		val pending = frame.forSelection(shows, null, listOf(movieView))
		pending.target shouldBe shows
		pending.titles shouldBe null
		val genres = RailTarget(CinemaPage.Genres)
		val drama = RailFrame(genres, "Drama", listOf(movieView), emptyList())
		drama.forSelection(genres, "Comedy", emptyList()).titles shouldBe null
	}
	test("A pending library can keep the last preview briefly but never open the wrong destination") {
		val old = RailFrame(movies, null, listOf(movieView), listOf(movieView))
		val shows = RailTarget(CinemaPage.Library, movieView.copy(id = UUID.randomUUID()))
		val pending = RailFrame(shows, null, null, listOf(movieView))
		val next = pending.visibleWhileLoading(old, expired = false)
		next shouldBe old
		next.forSelection(shows, null, emptyList()).titles shouldBe null
		pending.visibleWhileLoading(old, expired = true) shouldBe pending
		val empty = RailFrame(shows, null, emptyList(), listOf(movieView))
		empty.visibleWhileLoading(old, expired = false) shouldBe empty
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
