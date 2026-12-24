// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.preference.constant.NEXTUP_TIMER_DISABLED
import org.jellyfin.androidtv.preference.constant.NextUpBehavior
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.LocalShapes
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.compose.koinInject
import kotlin.math.roundToInt

@Composable
internal fun currentVideoPlayerLabel(): String {
	val context = LocalContext.current
	val user = koinInject<UserPreferences>()
	val external = koinInject<ExternalAppRepository>()
	val player = remember(context, user[UserPreferences.useExternalPlayer], user[UserPreferences.externalPlayerComponentName]) {
		external.getCurrentExternalPlayerApp(context)
	}
	return when {
		player != null -> "External   ·   ${player.loadLabel(context.packageManager)}"
		user[UserPreferences.playbackRewriteVideoEnabled] -> "Experimental player"
		else -> "Built-in player"
	}
}

private fun UserPreferences.nextUpSummary(): String {
	val timeout = this[UserPreferences.nextUpTimeout]
	return when {
		!this[UserPreferences.mediaQueuingEnabled] -> "Episode queue off"
		this[UserPreferences.nextUpBehavior] == NextUpBehavior.DISABLED -> "Next up screen off"
		timeout == NEXTUP_TIMER_DISABLED -> "Wait for confirmation"
		timeout == 1000 -> "Autoplay   ·   1 second"
		else -> "Autoplay   ·   ${timeout / 1000} seconds"
	}
}

@Composable
fun SettingsPlaybackScreen() {
	val context = LocalContext.current
	val router = LocalRouter.current
	val externalAppRepository = koinInject<ExternalAppRepository>()
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_playback)) },
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_tv_play), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.playback_video_player)) },
				trailingContent = {
					val iconDrawable = remember(context) {
						externalAppRepository.getCurrentExternalPlayerApp(context)?.loadIcon(context.packageManager)
					}
					Image(
						painter = if (iconDrawable == null) rememberAsyncImagePainter(R.mipmap.app_icon)
						else rememberAsyncImagePainter(iconDrawable),
						contentDescription = null,
						modifier = Modifier
							.size(24.dp)
							.clip(LocalShapes.current.small)
					)
				},
				captionContent = { Text(currentVideoPlayerLabel()) },
				onClick = { router.push(Routes.PLAYBACK_PLAYER) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_PLAYER)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_next_up), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback_next_up)) },
				captionContent = { Text(userPreferences.nextUpSummary()) },
				onClick = { router.push(Routes.PLAYBACK_NEXT_UP) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_NEXT_UP)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_subtitles), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_customization_subtitles)) },
				captionContent = { Text("Text size ${userPreferences[UserPreferences.subtitlesTextSize].roundToInt()}   ·   Preview and style") },
				onClick = { router.push(Routes.CUSTOMIZATION_SUBTITLES) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_SUBTITLES)
			)
		}

		item {
			val settings = koinInject<UserSettingPreferences>()
			val forward = settings[UserSettingPreferences.skipForwardLength] / 1000
			val back = settings[UserSettingPreferences.skipBackLength] / 1000
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_fast_forward), contentDescription = null) },
				headingContent = { Text("Skip and resume") },
				captionContent = { Text("Forward ${forward}s   ·   Back ${back}s") },
				onClick = { router.push(Routes.PLAYBACK_CONTROLS) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_CONTROLS)
			)
		}

		item {
			val bitrate = getQualityProfiles(context)[userPreferences[UserPreferences.maxBitrate]]
			val output = stringResource(userPreferences[UserPreferences.audioBehaviour].nameRes)
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_adjust), contentDescription = null) },
				headingContent = { Text("Picture and sound") },
				captionContent = { Text(listOfNotNull(bitrate?.let { "$it limit" }, output).joinToString("   ·   ")) },
				onClick = { router.push(Routes.PLAYBACK_PICTURE) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_PICTURE)
			)
		}

		item {
			val intro = koinInject<MediaSegmentRepository>().getDefaultSegmentTypeAction(MediaSegmentType.INTRO)
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_clapperboard), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback_media_segments)) },
				captionContent = { Text("Intros   ·   ${stringResource(intro.nameRes)}") },
				onClick = { router.push(Routes.PLAYBACK_MEDIA_SEGMENTS) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_MEDIA_SEGMENTS)
			)
		}

		item {
			val stillWatchingBehavior = userPreferences[UserPreferences.stillWatchingBehavior]
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_zzz), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback_inactivity_prompt)) },
				captionContent = { Text(stringResource(stillWatchingBehavior.nameRes)) },
				onClick = { router.push(Routes.PLAYBACK_INACTIVITY_PROMPT) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_INACTIVITY_PROMPT)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_trailer), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback_prerolls)) },
				captionContent = { Text(if (userPreferences[UserPreferences.cinemaModeEnabled]) "On" else "Off") },
				onClick = { router.push(Routes.PLAYBACK_PREROLLS) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_PREROLLS)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_photo), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.photo_player)) },
				captionContent = { Text("${userPreferences[UserPreferences.photoPlayerPresentationDelay] / 1000}s per photo") },
				onClick = { router.push(Routes.PLAYBACK_PHOTO_PLAYER) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_PHOTO_PLAYER)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_more), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback_advanced)) },
				captionContent = { Text("Video, audio, subtitle formats and diagnostics") },
				onClick = { router.push(Routes.PLAYBACK_ADVANCED) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_ADVANCED)
			)
		}
	}
}
