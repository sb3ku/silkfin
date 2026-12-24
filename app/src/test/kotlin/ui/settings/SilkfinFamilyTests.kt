package org.jellyfin.androidtv.ui.settings

import android.content.Context
import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.UserPolicy
import java.util.UUID

class SilkfinFamilyTests : FunSpec({
	test("PIN attempts slow down and repeated attempts receive a longer delay") {
		listOf(0, 4, 5, 9, 10, 11).map(::waitForPin) shouldBe listOf(0L, 0L, 30000L, 30000L, 300000L, 300000L)
	}
	test("The lock identifies both the profile and server") {
		val server = UUID.randomUUID()
		val user = UUID.randomUUID()
		val context = mockk<Context>()
		val prefs = mockk<SharedPreferences>()
		every { context.getSharedPreferences("silkfin_controls", 0) } returns prefs
		every { prefs.getString("child", null) } returns SilkfinPrefs.profile(server, user)
		SilkfinPrefs.allowed(context, server, user) shouldBe true
		SilkfinPrefs.allowed(context, UUID.randomUUID(), user) shouldBe false
		SilkfinPrefs.allowed(context, server, UUID.randomUUID()) shouldBe false
		every { prefs.getString("child", null) } returns null
		SilkfinPrefs.allowed(context, server, UUID.randomUUID()) shouldBe true
	}
	test("An unknown, admin or unrestricted account cannot enter Kids mode") {
		val policy = mockk<UserPolicy>(relaxed = true)
		every { policy.maxParentalRating } returns null
		every { policy.enableAllFolders } returns true
		SilkfinPrefs.eligible(null) shouldBe false
		SilkfinPrefs.eligible(policy) shouldBe false
		every { policy.enableAllFolders } returns false
		SilkfinPrefs.eligible(policy) shouldBe true
		every { policy.isAdministrator } returns true
		SilkfinPrefs.eligible(policy) shouldBe false
		every { policy.isAdministrator } returns false
		every { policy.enableContentDeletion } returns true
		SilkfinPrefs.eligible(policy) shouldBe false
	}
})
