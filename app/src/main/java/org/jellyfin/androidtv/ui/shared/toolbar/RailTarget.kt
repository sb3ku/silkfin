package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.ui.input.key.Key
import org.jellyfin.sdk.model.api.BaseItemDto

internal data class RailTarget(val page: CinemaPage, val library: BaseItemDto? = null) {
	fun needsPreview(current: CinemaPage, libraryId: String?) = page != current ||
		(page == CinemaPage.Library && library?.id?.toString() != libraryId)
}

internal fun railRight(key: Key, down: Boolean, repeats: Int, enter: () -> Unit): Boolean {
	if (key != Key.DirectionRight) return false
	if (down && repeats == 0) enter()
	return true
}
