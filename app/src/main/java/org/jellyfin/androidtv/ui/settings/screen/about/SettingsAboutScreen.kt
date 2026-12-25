// Modified for Silkfin on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.settings.screen.about

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.util.copyAction

@Composable
fun SettingsAboutScreen(launchedFromLogin: Boolean = false) {
	val router = LocalRouter.current

	SettingsColumn {
		if (launchedFromLogin) item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_login).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_about_title)) },
			)
		} else item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_about_title)) },
			)
		}

		item {
			val heading = "Silkfin"
			val caption = "${BuildConfig.VERSION_NAME}   ·   Independent Jellyfin client   ·   GPL v2"
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.btr_nav_mark), contentDescription = null) },
				headingContent = { Text(heading) },
				captionContent = { Text(caption) },
				onClick = copyAction(ClipData.newPlainText(heading, caption)),
				modifier = Modifier.focusKey("version")
			)
		}

		item {
			ListButton(
				leadingContent = { Image(painterResource(R.drawable.silkfin_tmdb), "TMDB", Modifier.width(48.dp)) },
				headingContent = { Text("Movie ratings") },
				captionContent = { Text("This product uses the TMDB API but is not endorsed or certified by TMDB.") },
				onClick = { router.push(Routes.LICENSES) },
				modifier = Modifier.focusKey("movie_ratings"),
			)
		}

		item {
			val heading = stringResource(R.string.pref_device_model)
			val caption = "${Build.MANUFACTURER} ${Build.MODEL}"
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_tv), contentDescription = null) },
				headingContent = { Text(heading) },
				captionContent = { Text(caption) },
				onClick = copyAction(ClipData.newPlainText(heading, caption)),
				modifier = Modifier.focusKey("device_model")
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_guide), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.licenses_link)) },
				onClick = { router.push(Routes.LICENSES) },
				modifier = Modifier.focusKey(Routes.LICENSES)
			)
		}

		item {
			ProjectLink("Data and privacy", "https://github.com/sb3ku/silkfin/blob/main/docs/privacy.md")
		}

		item {
			ProjectLink("Source code", "https://github.com/sb3ku/silkfin")
		}

		if (!launchedFromLogin) item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_flask), contentDescription = null) },
				headingContent = { Text("Advanced developer tools") },
				captionContent = { Text("Debugging, experimental playback and cache controls") },
				onClick = { router.push(Routes.DEVELOPER) },
				modifier = Modifier.focusKey(Routes.DEVELOPER)
			)
		}
	}
}

@Composable
private fun ProjectLink(label: String, url: String) {
	val uriHandler = LocalUriHandler.current
	val copyUrl = copyAction(ClipData.newPlainText(label, url))
	ListButton(
		leadingContent = { Icon(painterResource(R.drawable.ic_info), contentDescription = null) },
		headingContent = { Text(label) },
		captionContent = { Text(url) },
		onClick = {
			try {
				uriHandler.openUri(url)
			} catch (_: IllegalArgumentException) {
				// Android TV devices may have no browser installed.
				copyUrl()
			}
		},
		modifier = Modifier.focusKey(url)
	)
}
