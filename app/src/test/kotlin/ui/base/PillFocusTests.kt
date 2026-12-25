package org.jellyfin.androidtv.ui.base.button

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PillFocusTests : FunSpec({
	test("Solid pills grow into their slot without crossing the clip at either edge of a menu") {
		val scales = (0..100).map { pillFocusScale(it / 100f) }
		scales.all { it > 0f && it <= 1f } shouldBe true
		scales.zipWithNext().all { (before, after) -> before < after } shouldBe true
		scales.last() shouldBe 1f
	}
})
