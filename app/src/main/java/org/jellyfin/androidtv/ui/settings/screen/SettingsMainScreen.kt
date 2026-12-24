// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.screen.playback.currentVideoPlayerLabel
import org.koin.compose.koinInject

@Composable
fun SettingsMainScreen() {
	val router = LocalRouter.current
	val user = koinInject<UserPreferences>()
	val login = koinInject<AuthenticationPreferences>()
	val telemetry = koinInject<TelemetryPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.app_name).uppercase()) },
				headingContent = { Text(stringResource(R.string.settings)) },
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_tv_play), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback)) },
				captionContent = { Text(currentVideoPlayerLabel()) },
				onClick = { router.push(Routes.PLAYBACK) },
				modifier = Modifier.focusKey(Routes.PLAYBACK),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_adjust), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_customization)) },
				captionContent = {
					val theme = stringResource(user[UserPreferences.appTheme].nameRes)
					val clock = stringResource(user[UserPreferences.clockBehavior].nameRes)
					Text("$theme   ·   Clock $clock")
				},
				onClick = { router.push(Routes.CUSTOMIZATION) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_users), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_login)) },
				captionContent = {
					Text(when (login[AuthenticationPreferences.autoLoginUserBehavior]) {
						UserSelectBehavior.DISABLED -> "Ask who’s watching"
						UserSelectBehavior.LAST_USER -> "Auto sign-in   ·   Last user"
						UserSelectBehavior.SPECIFIC_USER -> "Auto sign-in   ·   Selected user"
					})
				},
				onClick = { router.push(Routes.AUTHENTICATION) },
				modifier = Modifier.focusKey(Routes.AUTHENTICATION),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_error), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_telemetry_category)) },
				captionContent = {
					Text(when {
						!telemetry[TelemetryPreferences.crashReportEnabled] -> "Off"
						telemetry[TelemetryPreferences.crashReportIncludeLogs] -> "On   ·   Logs included"
						else -> "On   ·   Logs excluded"
					})
				},
				onClick = { router.push(Routes.TELEMETRY) },
				modifier = Modifier.focusKey(Routes.TELEMETRY),
			)

		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.btr_nav_mark), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_about_title)) },
				captionContent = { Text("Reelshade   ·   ${BuildConfig.VERSION_NAME}") },
				onClick = { router.push(Routes.ABOUT) },
				modifier = Modifier.focusKey(Routes.ABOUT),
			)
		}
	}
}
