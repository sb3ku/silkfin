package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.ui.base.OkHold
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.io.IOException
import java.util.UUID

class MovieRemovalTests : FunSpec({
	val movie = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "Test film", productionYear = 2021, canDelete = true,
	)
	val preview = Json.decodeFromString<RemovalReply>(
		"""{"ready":true,"itemId":"${movie.id}","title":"Test film","year":2021,"hasRequest":true,"sizeBytes":123,"ticket":"first"}""",
	)
	fun confirmation(
		itemId: String? = preview.itemId,
		title: String? = preview.title,
		year: Int? = preview.year,
		hasRequest: Boolean? = preview.hasRequest,
		sizeBytes: Long? = preview.sizeBytes,
		ticket: String? = "second",
	) = RemovalReply(true, itemId, title, year, hasRequest, sizeBytes, ticket)
	val confirmed = confirmation()
	val down = 50_000L
	fun OkHold.up(elapsed: Long, canceled: Boolean = false) = release(23, 7, down, down + elapsed, canceled)

	test("Both replies validate before a single held OK releases the second ticket") {
		val events = mutableListOf<String>()
		removeMovie(movie, request = { step, ticket ->
			events += "$step $ticket"
			when (step) {
				"Preview" -> preview
				"Confirm" -> confirmed
				"Execute" -> RemovalReply(ok = true)
				else -> error("Unexpected step $step")
			}
		}, review = { plan ->
			plan shouldBe preview
			events += "review"
			val hold = OkHold(23, 7, down)
			if (!hold.up(3_000)) throw CancellationException()
			hold.up(3_001) shouldBe false
		})
		events shouldBe listOf("Preview null", "Confirm first", "review", "Execute second")
	}

	test("A short, expired, canceled or unfocused press cannot execute") {
		val invalid = listOf<(OkHold) -> Boolean>(
			{ it.up(2_999) }, { it.up(10_000) }, { it.up(3_000, canceled = true) },
			{ it.cancel(); it.up(3_000) },
		)
		for (release in invalid) {
			val requests = mutableListOf<String>()
			shouldThrow<CancellationException> {
				removeMovie(movie, request = { step, _ ->
					requests += step
					if (step == "Preview") preview else confirmed
				}, review = {
					if (!release(OkHold(23, 7, down))) throw CancellationException()
				})
			}
			requests shouldBe listOf("Preview", "Confirm")
		}
	}

	test("Cancel while verifying does not open review or execute") {
		val requests = mutableListOf<String>()
		shouldThrow<CancellationException> {
			removeMovie(movie, request = { step, _ ->
				requests += step
				if (step == "Confirm") throw CancellationException()
				preview
			}, review = { requests += "Unexpected review" })
		}
		requests shouldBe listOf("Preview", "Confirm")
	}

	test("Missing permissions or mismatched movie identity block review") {
		for (target in listOf(
			movie.copy(canDelete = false), movie.copy(canDelete = null), movie.copy(id = UUID.randomUUID()),
			movie.copy(name = "Other"), movie.copy(productionYear = 2000), movie.copy(type = BaseItemKind.EPISODE),
			movie.copy(name = " "), movie.copy(productionYear = null),
		)) {
			val requests = mutableListOf<String>()
			val result = runCatching {
				removeMovie(target, request = { step, _ ->
					requests += step
					preview
				}, review = { requests += "Unexpected review" })
			}
			result.isFailure shouldBe true
			val allowed = target.canDelete == true && target.type == BaseItemKind.MOVIE &&
				!target.name.isNullOrBlank() && target.productionYear != null
			requests shouldBe if (allowed) listOf("Preview") else emptyList()
		}
	}

	test("Incomplete or changed details and invalid tickets block review and execution") {
		suspend fun rejected(first: RemovalReply, second: RemovalReply, expected: List<String>) {
			val requests = mutableListOf<String>()
			val result = runCatching {
				removeMovie(movie, request = { step, _ ->
					requests += step
					if (step == "Preview") first else second
				}, review = { requests += "Unexpected review" })
			}
			result.isFailure shouldBe true
			requests shouldBe expected
		}
		val invalid = listOf(
			RemovalReply(ready = false), confirmation(ticket = null), confirmation(ticket = " "),
			confirmation(itemId = UUID.randomUUID().toString()), confirmation(title = "Other"), confirmation(year = 2022),
			confirmation(itemId = null), confirmation(title = null), confirmation(year = null),
			confirmation(hasRequest = null), confirmation(sizeBytes = null), confirmation(sizeBytes = 0L),
		)
		for (bad in invalid) rejected(bad, confirmed, listOf("Preview"))
		for (bad in invalid + listOf(preview, confirmation(hasRequest = false), confirmation(sizeBytes = 124L))) {
			rejected(preview, bad, listOf("Preview", "Confirm"))
		}
	}

	test("An ambiguous execution failure is never retried") {
		val requests = mutableListOf<String>()
		val result = runCatching {
			removeMovie(movie, request = { step, _ ->
				requests += step
				when (step) {
					"Preview" -> preview
					"Confirm" -> confirmed
					else -> throw IOException()
				}
			}, review = { })
		}
		(result.exceptionOrNull() is IOException) shouldBe true
		requests shouldBe listOf("Preview", "Confirm", "Execute")
	}
})
