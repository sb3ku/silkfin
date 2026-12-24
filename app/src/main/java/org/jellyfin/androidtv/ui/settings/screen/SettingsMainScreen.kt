// Modified for Silkfin on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.androidtv.ui.base.CinemaMuted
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
private fun DestinationChevron() {
	Icon(painterResource(R.drawable.wave_right), null, Modifier.size(15.dp), CinemaMuted)
}

@Composable
fun SettingsMainScreen() {
	val router = LocalRouter.current
	val guard = org.jellyfin.androidtv.ui.settings.rememberAdminGuard()
	val user = koinInject<UserPreferences>()
	val login = koinInject<AuthenticationPreferences>()
	val telemetry = koinInject<TelemetryPreferences>()

	SettingsColumn {
		item {
			ListSection(
				leadingContent = { Image(painterResource(R.drawable.btr_nav_mark), null, Modifier.size(34.dp)) },
				overlineContent = { Text(stringResource(R.string.app_name).uppercase(), letterSpacing = 1.4.sp) },
				headingContent = {
					Text(stringResource(R.string.settings), fontSize = 23.sp, lineHeight = 28.sp,
						letterSpacing = (-.6).sp, fontWeight = FontWeight.Bold)
				},
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.btr_nav_mark), null) },
				headingContent = { Text("Silkfin") },
				captionContent = { Text("Home layout, motion, spoilers & family controls") },
				trailingContent = { DestinationChevron() },
				onClick = { router.push(Routes.SILKFIN) },
				modifier = Modifier.focusKey(Routes.SILKFIN),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.wave_tv), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback)) },
				captionContent = { Text(currentVideoPlayerLabel()) },
				trailingContent = { DestinationChevron() },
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
				trailingContent = { DestinationChevron() },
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
				trailingContent = { DestinationChevron() },
				onClick = { guard { router.push(Routes.AUTHENTICATION) } },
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
				trailingContent = { DestinationChevron() },
				onClick = { router.push(Routes.TELEMETRY) },
				modifier = Modifier.focusKey(Routes.TELEMETRY),
			)
		}

		item { Column { org.jellyfin.androidtv.ui.settings.SilkfinUpdateSettings() } }

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.wave_info), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_about_title)) },
				captionContent = { Text("Silkfin   ·   ${BuildConfig.VERSION_NAME}") },
				trailingContent = { DestinationChevron() },
				onClick = { router.push(Routes.ABOUT) },
				modifier = Modifier.focusKey(Routes.ABOUT),
			)
		}
	}
}
