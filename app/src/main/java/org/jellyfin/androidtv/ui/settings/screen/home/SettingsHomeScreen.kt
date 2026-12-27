// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen.home

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.leanback.widget.ListRow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.home.HomeFragment
import org.jellyfin.androidtv.ui.home.HomeRowsFragment
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

internal val HomeSectionType.tvLabel: String
	get() = when (this) {
		HomeSectionType.LATEST_MEDIA -> "New in each library"
		HomeSectionType.LIBRARY_TILES_SMALL -> "Library tiles"
		HomeSectionType.LIBRARY_BUTTONS -> "Library shortcuts"
		HomeSectionType.RESUME -> "Continue Watching"
		HomeSectionType.RESUME_AUDIO -> "Continue listening"
		HomeSectionType.RESUME_BOOK -> "Continue reading"
		HomeSectionType.ACTIVE_RECORDINGS -> "Recordings"
		HomeSectionType.NEXT_UP -> "Next up"
		HomeSectionType.LIVE_TV -> "Live TV"
		HomeSectionType.NONE -> "Empty slot"
	}

internal fun HomeSectionType.hiddenReason(liveTv: Boolean): String? = when (this) {
	HomeSectionType.LIBRARY_TILES_SMALL, HomeSectionType.LIBRARY_BUTTONS -> "Side menu only"
	HomeSectionType.RESUME_BOOK -> "Hidden on TV"
	HomeSectionType.NONE -> "Hidden"
	HomeSectionType.LIVE_TV -> if (!liveTv) "No Live TV access" else null
	else -> null
}

// Read the actual shelves behind Settings without loading the library a second time.
private fun FragmentManager.loadedHomeRows(): List<String>? {
	for (fragment in fragments) {
		if (!fragment.isVisible) continue
		if (fragment is HomeRowsFragment) {
			val args = fragment.arguments
			if (args?.getString(HomeFragment.LIBRARY) != null || args?.getString(HomeFragment.GENRE) != null ||
				args?.getBoolean(HomeFragment.FAVORITES) == true) continue
			val rows = fragment.adapter ?: continue
			return (0 until rows.size()).mapNotNull { index ->
				val row = rows[index] as? ListRow ?: return@mapNotNull null
				row.headerItem?.name?.takeIf { row.adapter.size() > 0 }
			}.ifEmpty { null }
		}
		fragment.childFragmentManager.loadedHomeRows()?.let { return it }
	}
	return null
}

@Composable
fun SettingsHomeScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val userSettingPreferences = koinInject<UserSettingPreferences>()
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val liveTv = user?.policy?.enableLiveTvAccess == true
	val activity = LocalActivity.current as? FragmentActivity
	val loaded = remember(activity) { activity?.supportFragmentManager?.loadedHomeRows() }
	val configured = userSettingPreferences.activeHomesections.filter { it.hiddenReason(liveTv) == null }
		.ifEmpty { listOf(HomeSectionType.LATEST_MEDIA) }.map { if (it == HomeSectionType.NEXT_UP) HomeSectionType.RESUME.tvLabel else it.tvLabel }.distinct()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_customization).uppercase()) },
				headingContent = { Text(stringResource(R.string.home_prefs)) },
				captionContent = {
					val prefix = if (loaded == null) "Order when populated" else "Currently on Home"
					Text("$prefix\n${(loaded ?: configured).joinToString("   ›   ")}")
				},
			)
		}

		itemsIndexed(userSettingPreferences.homesections) { index, section ->
			val type = userSettingPreferences[section]
			val status = type.hiddenReason(liveTv) ?: when {
				type == HomeSectionType.NEXT_UP -> "Included in Continue Watching"
				loaded == null -> "Shown when populated"
				type == HomeSectionType.LATEST_MEDIA && loaded.any { it.startsWith("New in ") } -> "On Home"
				type.tvLabel in loaded -> "On Home"
				else -> "Empty or still loading"
			}
			ListButton(
				headingContent = { Text(type.tvLabel) },
				captionContent = { Text("Slot ${index + 1}   ·   $status") },
				onClick = { router.push(Routes.HOME_SECTION, mapOf("index" to index.toString())) },
				modifier = Modifier.focusKey("home_section_$index")
			)
		}

		item {
			ListSection(
				headingContent = { Text(HomeSectionType.NEXT_UP.tvLabel) },
			)
		}

		item {
			val homeNextUpMaxDays by rememberPreference(userPreferences, UserPreferences.homeNextUpMaxDays)
			val options = getNextUpCutoffOptions()
			val selectedCaption = options.firstOrNull { it.first == homeNextUpMaxDays }?.second
				?: stringResource(R.string.home_next_up_max_days_disabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.home_next_up_max_days)) },
				captionContent = { Text(selectedCaption) },
				onClick = { router.push(Routes.HOME_NEXT_UP_CUTOFF) },
				modifier = Modifier.focusKey(Routes.HOME_NEXT_UP_CUTOFF)
			)
		}
	}
}
