package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.design.Tokens
import org.koin.compose.koinInject
import kotlin.math.roundToInt

@Composable
fun SettingsPlaybackControlsScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val settings = koinInject<UserSettingPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_playback).uppercase()) },
				headingContent = { Text("Skip and resume") },
			)
		}

		for (skip in listOf(UserSettingPreferences.skipForwardLength, UserSettingPreferences.skipBackLength)) item {
			var length by rememberPreference(settings, skip)
			val interaction = remember { MutableInteractionSource() }
			val label = if (skip == UserSettingPreferences.skipForwardLength) "Skip forward" else "Skip back"
			ListControl(
				headingContent = { Text(label) },
				interactionSource = interaction,
				modifier = Modifier.focusKey(skip.key)
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					RangeControl(
						modifier = Modifier.height(4.dp).weight(1f),
						interactionSource = interaction,
						min = 5_000f,
						max = 30_000f,
						stepForward = 5_000f,
						value = length.toFloat(),
						onValueChange = { length = it.roundToInt() }
					)
					Spacer(Modifier.width(Tokens.Space.spaceSm))
					Text("${length / 1000}s")
				}
			}
		}

		item {
			var resumeSubtractDuration by rememberPreference(userPreferences, UserPreferences.resumeSubtractDuration)
			val options = getResumeSubtractDurationOptions()

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_resume_preroll)) },
				captionContent = { Text(options[resumeSubtractDuration].orEmpty()) },
				onClick = { router.push(Routes.PLAYBACK_RESUME_SUBTRACT_DURATION) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_RESUME_SUBTRACT_DURATION)
			)
		}
	}
}

@Composable
fun SettingsPlaybackPictureScreen() {
	val context = LocalContext.current
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_playback).uppercase()) },
				headingContent = { Text("Picture and sound") },
			)
		}

		item {
			var maxBitrate by rememberPreference(userPreferences, UserPreferences.maxBitrate)
			val options = getQualityProfiles(context)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_max_bitrate_title)) },
				captionContent = { Text(options[maxBitrate].orEmpty()) },
				onClick = { router.push(Routes.PLAYBACK_MAX_BITRATE) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_MAX_BITRATE)
			)
		}

		item {
			var playerZoomMode by rememberPreference(userPreferences, UserPreferences.playerZoomMode)

			ListButton(
				headingContent = { Text(stringResource(R.string.default_video_zoom)) },
				captionContent = { Text(stringResource(playerZoomMode.nameRes)) },
				onClick = { router.push(Routes.PLAYBACK_ZOOM_MODE) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_ZOOM_MODE)
			)
		}

		item {
			var refreshRateSwitchingBehavior by rememberPreference(userPreferences, UserPreferences.refreshRateSwitchingBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_refresh_switching)) },
				captionContent = { Text(stringResource(refreshRateSwitchingBehavior.nameRes)) },
				onClick = { router.push(Routes.PLAYBACK_REFRESH_RATE_SWITCHING_BEHAVIOR) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_REFRESH_RATE_SWITCHING_BEHAVIOR)
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_audio)) }) }

		item {
			var audioBehaviour by rememberPreference(userPreferences, UserPreferences.audioBehaviour)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_audio_output)) },
				captionContent = { Text(stringResource(audioBehaviour.nameRes)) },
				onClick = { router.push(Routes.PLAYBACK_AUDIO_BEHAVIOR) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_AUDIO_BEHAVIOR)
			)
		}

		item {
			var audioNightMode by rememberPreference(userPreferences, UserPreferences.audioNightMode)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_audio_night_mode)) },
				trailingContent = { Checkbox(checked = audioNightMode) },
				onClick = { audioNightMode = !audioNightMode },
				modifier = Modifier.focusKey("audio_night_mode")
			)
		}
	}
}
