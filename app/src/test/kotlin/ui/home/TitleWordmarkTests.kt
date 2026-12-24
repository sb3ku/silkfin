package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.presentation.movieCaption

class TitleWordmarkTests : FunSpec({
	test("Movie intro respects editions and ends at a sentence or word boundary") {
		val first = "A visitor arrives in a small mountain town."
		movieIntro("Drive", 1997, first + " Something happens.".repeat(7)) shouldBe first + " Something happens.".repeat(2)
		movieIntro("Another film", null, "word ".repeat(30)) shouldBe "word ".repeat(19).trimEnd() + "…"
	}
	test("Keep the distinguishing part of a long franchise name under the logo") {
		movieCaption("Harry Potter and the Prisoner of Azkaban") shouldBe "Prisoner of Azkaban"
		movieCaption("Beauty and the Beast") shouldBe "Beauty and the Beast"
		movieCaption("The Lord of the Rings: The Two Towers") shouldBe "The Two Towers"
	}
	test("Long names wrap at a word boundary and keep punctuation") {
		val design = titleDesign("An Unexpected Journey Across the Mountains", listOf("Adventure"))
		design.style shouldBe TitleStyle.Epic
		design.lettering.lines().size shouldBe 2
		design.lettering.replace('\n', ' ') shouldBe "AN UNEXPECTED JOURNEY ACROSS THE MOUNTAINS"
	}
	test("The subtitle gets its own line for a crime film") {
		titleDesign("Night Shift: After Dark", listOf("Crime")).lettering shouldBe "NIGHT SHIFT:\nAFTER DARK"
		titleDesign("  Night  Shift  ", listOf("Crime")).style shouldBe TitleStyle.Condensed
	}
	test("Ordinary names and titles in other scripts retain the user's lettering") {
		titleDesign("The Office", emptyList()) shouldBe TitleDesign("The Office", TitleStyle.Modern)
		titleDesign("天空の城", listOf("Fantasy")) shouldBe TitleDesign("天空の城", TitleStyle.Modern)
		titleDesign("  ", emptyList()).lettering shouldBe ""
	}
})
