package org.jellyfin.androidtv.ui.requests

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class CleanupHoldTests : FunSpec({
	val request = CleanupScope.RequestOnly
	val combined = CleanupScope.WithRadarr
	val pressedAt = 50_000L
	fun press(target: CleanupScope = request) = CleanupHold(target, 23, 7, pressedAt)
	fun CleanupHold.up(
		target: CleanupScope = request,
		key: Int = 23,
		device: Int = 7,
		downTime: Long = pressedAt,
		elapsed: Long = 3_000L,
		canceled: Boolean = false,
	) = release(target, key, device, downTime, downTime + elapsed, canceled)

	suspend fun prepared(): CleanupHold {
		val hold = press()
		hold.verify { _, _ -> CleanupReply("preview", false) }
		return hold
	}

	test("Request only uses its preview ticket exactly once") {
		val hold = press()
		val steps = mutableListOf<String>()
		hold.verify { step, ticket ->
			steps += step
			ticket shouldBe null
			CleanupReply("preview", false)
		}
		steps shouldBe listOf("Preview")
		hold.up() shouldBe "preview"
		hold.up() shouldBe null
	}

	test("Combined removal exchanges the preview for a fresh confirmation without executing") {
		val hold = press(combined)
		val steps = mutableListOf<Pair<String, String?>>()
		hold.verify { step, ticket ->
			steps += step to ticket
			CleanupReply(if (step == "Preview") "preview" else "confirmation", true)
		}
		steps shouldBe listOf("Preview" to null, "Confirm" to "preview")
		hold.up(combined) shouldBe "confirmation"
		hold.up(combined) shouldBe null
	}

	test("Only releases between three seconds inclusive and ten seconds exclusive qualify") {
		for (elapsed in listOf(-1L, 0L, 2_999L, 10_000L, 30_000L)) {
			val hold = prepared()
			hold.up(elapsed = elapsed) shouldBe null
			hold.up() shouldBe null
		}
		for (elapsed in listOf(3_000L, 3_001L, 9_999L)) prepared().up(elapsed = elapsed) shouldBe "preview"
	}

	test("A mismatched or canceled release consumes the hold without returning a ticket") {
		val invalid = listOf<(CleanupHold) -> String?>(
			{ it.up(target = combined) },
			{ it.up(key = 66) },
			{ it.up(device = 8) },
			{ it.up(downTime = pressedAt + 1) },
			{ it.up(canceled = true) },
		)
		for (release in invalid) {
			val hold = prepared()
			release(hold) shouldBe null
			hold.up() shouldBe null
		}
	}

	test("Focus loss invalidates a verified hold and a preview still in flight") {
		val verified = prepared()
		verified.cancel()
		verified.up() shouldBe null
		val pending = press()
		pending.verify { _, _ ->
			pending.cancel()
			CleanupReply("late", false)
		}
		pending.up() shouldBe null
	}

	test("A late response cannot arm a press already released before verification completed") {
		for (elapsed in listOf(400L, 3_500L)) {
			val hold = press()
			hold.verify { _, _ ->
				hold.up(elapsed = elapsed) shouldBe null
				CleanupReply("late", false)
			}
			hold.up(elapsed = 4_000L) shouldBe null
		}
	}

	test("A combined hold cannot use the preview while confirmation is outstanding") {
		val hold = press(combined)
		hold.verify { step, _ ->
			if (step == "Preview") CleanupReply("preview", false) else {
				hold.up(combined) shouldBe null
				CleanupReply("late", false)
			}
		}
		hold.up(combined) shouldBe null
	}

	test("Malformed previews do not authorize a release") {
		for (ticket in listOf(null, "", "   ")) {
			val hold = press()
			shouldThrow<IllegalStateException> { hold.verify { _, _ -> CleanupReply(ticket, false) } }
			hold.up() shouldBe null
		}
	}

	test("A missing, reused or inconsistent confirmation leaves no usable ticket") {
		for (reply in listOf(CleanupReply(null, true), CleanupReply(" ", true), CleanupReply("preview", true), CleanupReply("new", false))) {
			val hold = press(combined)
			shouldThrow<IllegalStateException> {
				hold.verify { step, _ -> if (step == "Preview") CleanupReply("preview", true) else reply }
			}
			hold.up(combined) shouldBe null
		}
	}
})
