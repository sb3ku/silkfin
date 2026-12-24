// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen.playback

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.preference.UserPreferences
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
import org.jellyfin.androidtv.ui.settings.composable.SettingsAsyncActionListButton
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.profile.createDeviceProfileReport
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.clientLogApi
import org.jellyfin.sdk.model.ServerVersion
import org.koin.compose.koinInject
import java.text.DecimalFormat
import kotlin.math.roundToLong

@Composable
fun SettingsPlaybackAdvancedScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_playback).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_playback_advanced)) },
			)
		}

		item { ListSection(headingContent = { Text("Video and buffering") }) }

		item {
			var bufferLength by rememberPreference(userPreferences, UserPreferences.bufferLength)

			ListButton(
				headingContent = { Text(stringResource(R.string.playback_buffer_length)) },
				captionContent = { Text(stringResource(bufferLength.nameRes)) },
				onClick = { router.push(Routes.PLAYBACK_BUFFER_LENGTH) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_BUFFER_LENGTH)
			)
		}

		item {
			var videoStartDelay by rememberPreference(userPreferences, UserPreferences.videoStartDelay)
			val interactionSource = remember { MutableInteractionSource() }

			ListControl(
				headingContent = { Text(stringResource(R.string.video_start_delay)) },
				interactionSource = interactionSource,
				modifier = Modifier.focusKey("video_start_delay")
			) {
				Row(
					verticalAlignment = Alignment.CenterVertically,
				) {
					RangeControl(
						modifier = Modifier
							.height(4.dp)
							.weight(1f),
						interactionSource = interactionSource,
						// 0 - 5 seconds with 0.25 second increment
						min = 0_000f,
						max = 5_000f,
						stepForward = 250f,
						value = videoStartDelay.toFloat(),
						onValueChange = { videoStartDelay = it.roundToLong() }
					)

					Spacer(Modifier.width(Tokens.Space.spaceSm))

					Box(
						modifier = Modifier.sizeIn(minWidth = 48.dp),
						contentAlignment = Alignment.CenterEnd
					) {
						val formatter = remember { DecimalFormat("0.##") }
						Text("${formatter.format(videoStartDelay / 1000f)}s")
					}
				}
			}
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.preference_hdr_overrides)) },
				captionContent = { Text(stringResource(R.string.preference_hdr_overrides_summary)) },
				onClick = { router.push(Routes.PLAYBACK_HDR_OVERRIDES) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_HDR_OVERRIDES)
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.preference_codecs)) },
				captionContent = { Text(stringResource(R.string.preference_codecs_summary)) },
				onClick = { router.push(Routes.PLAYBACK_CODEC) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_CODEC)
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_audio)) }) }

		item {
			var preferExoPlayerFfmpeg by rememberPreference(userPreferences, UserPreferences.preferExoPlayerFfmpeg)
			ListButton(
				headingContent = { Text(stringResource(R.string.prefer_exoplayer_ffmpeg)) },
				trailingContent = { Checkbox(checked = preferExoPlayerFfmpeg) },
				captionContent = { Text(stringResource(R.string.prefer_exoplayer_ffmpeg_content)) },
				onClick = { preferExoPlayerFfmpeg = !preferExoPlayerFfmpeg },
				modifier = Modifier.focusKey("prefer_exoplayer_ffmpeg")
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_subtitles)) }) }

		item {
			var pgsDirectPlay by rememberPreference(userPreferences, UserPreferences.pgsDirectPlay)

			ListButton(
				headingContent = { Text(stringResource(R.string.preference_enable_pgs)) },
				captionContent = { Text(stringResource(R.string.preference_enable_pgs_description)) },
				trailingContent = { Checkbox(checked = pgsDirectPlay) },
				onClick = { pgsDirectPlay = !pgsDirectPlay },
				modifier = Modifier.focusKey("pgs_direct_play")
			)
		}

		item {
			var assDirectPlay by rememberPreference(userPreferences, UserPreferences.assDirectPlay)

			ListButton(
				headingContent = { Text(stringResource(R.string.preference_enable_ass)) },
				captionContent = { Text(stringResource(R.string.preference_enable_ass_description)) },
				trailingContent = { Checkbox(checked = assDirectPlay) },
				onClick = { assDirectPlay = !assDirectPlay },
				modifier = Modifier.focusKey("ass_direct_play")
			)
		}

		item {
			var subtitlesBurnDuringTranscode by rememberPreference(userPreferences, UserPreferences.subtitlesBurnDuringTranscode)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_burn_subtitles_when_transcoding)) },
				captionContent = { Text(stringResource(R.string.pref_burn_subtitles_when_transcoding_description)) },
				trailingContent = { Checkbox(checked = subtitlesBurnDuringTranscode) },
				onClick = { subtitlesBurnDuringTranscode = !subtitlesBurnDuringTranscode },
				modifier = Modifier.focusKey("subtitles_burn_during_transcode")
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_live_tv_cat)) }) }

		item {
			var liveTvDirectPlayEnabled by rememberPreference(userPreferences, UserPreferences.liveTvDirectPlayEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_direct_stream_live)) },
				trailingContent = { Checkbox(checked = liveTvDirectPlayEnabled) },
				onClick = { liveTvDirectPlayEnabled = !liveTvDirectPlayEnabled },
				modifier = Modifier.focusKey("live_tv_direct_play_enabled")
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_troubleshooting)) }) }

		item {
			ListButton(
				headingContent = { Text("Device report") },
				captionContent = { Text("Review before sending to your server.") },
				onClick = { router.push(Routes.PLAYBACK_REPORT) },
				modifier = Modifier.focusKey(Routes.PLAYBACK_REPORT)
			)
		}
	}
}

@Composable
fun SettingsPlaybackReportScreen() {
	val context = LocalContext.current
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val server by koinInject<ServerRepository>().currentServer.collectAsState()
	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_troubleshooting).uppercase()) },
				headingContent = { Text("Device report") },
				captionContent = { Text("Send device information and playback capabilities to ${server?.name ?: "the current server"}?") }
			)
		}
		item {
			ListButton(
				headingContent = { Text("Cancel") },
				onClick = { router.back() },
				modifier = Modifier.focusKey("cancel_report", initialFocus = true)
			)
		}
		item {
			val api = koinInject<ApiClient>()
			val serverVersion = koinInject<ServerVersion>()

			SettingsAsyncActionListButton(
				headingContent = { Text(stringResource(R.string.pref_report_device_profile_title)) },
				captionContent = { Text(stringResource(R.string.pref_report_device_profile_summary)) },
				action = {
					val report = createDeviceProfileReport(context, userPreferences, serverVersion)
					val response by api.clientLogApi.logFile(report)
					response
				},
				onSuccess = { result ->
					Toast.makeText(
						context,
						@SuppressLint("LocalContextGetResourceValueCall")
						context.getString(R.string.pref_report_device_profile_success, result.fileName),
						Toast.LENGTH_LONG
					).show()
				},
				onFailure = {
					Toast.makeText(context, R.string.pref_report_device_profile_failure, Toast.LENGTH_LONG).show()
				},
				modifier = Modifier.focusKey("report_device_profile")
			)
		}
	}
}
