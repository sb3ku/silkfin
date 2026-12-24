// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsTelemetryScreen() {
	val telemetryPreferences = koinInject<TelemetryPreferences>()
	val server by koinInject<ServerRepository>().currentServer.collectAsState()
	val destination = server?.name?.takeIf { it.isNotBlank() } ?: "your last used server"

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_telemetry_category)) },
				captionContent = { Text("Reelshade reports include the error trace, crash time, app version and device details.") },
			)
		}

		item {
			var crashReportEnabled by rememberPreference(telemetryPreferences, TelemetryPreferences.crashReportEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_crash_reports)) },
				trailingContent = { Checkbox(checked = crashReportEnabled) },
				captionContent = {
					if (crashReportEnabled) Text("Crash reports go to $destination.")
					else Text(stringResource(R.string.pref_crash_reports_disabled))
				},
				onClick = { crashReportEnabled = !crashReportEnabled },
				modifier = Modifier.focusKey("crash_report_enabled")
			)
		}

		item {
			var crashReportIncludeLogs by rememberPreference(telemetryPreferences, TelemetryPreferences.crashReportIncludeLogs)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_crash_report_logs)) },
				trailingContent = { Checkbox(checked = crashReportIncludeLogs) },
				captionContent = {
					Text("When reporting is on, Android logs can include recent playback activity, file names and server details.")
				},
				onClick = { crashReportIncludeLogs = !crashReportIncludeLogs },
				modifier = Modifier.focusKey("crash_report_logs")
			)
		}
	}
}
