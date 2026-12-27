// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.itemdetail

import androidx.core.view.isVisible
import androidx.leanback.widget.Row
import org.jellyfin.androidtv.data.model.InfoItem
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

class MyDetailsOverviewRow @JvmOverloads constructor(
	val item: BaseItemDto,
	var imageDrawable: String? = null,
	var summary: String? = null,
	var infoItem1: InfoItem? = null,
	var infoItem2: InfoItem? = null,
	var infoItem3: InfoItem? = null,
	var selectedMediaSourceIndex: Int = 0,
) : Row() {
	var movieTabs: MovieTabs? = null
	private val _actions = mutableListOf<TextUnderButton>()
	internal var collectionAction: TextUnderButton? = null
	val actions get() = _actions + listOfNotNull(collectionAction)
	val visibleActions get() = _actions.count { it.isVisible }

	fun needsCover(backdrop: BackdropBehavior): Boolean = when (item.type) {
		BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.SERIES, BaseItemKind.SEASON, BaseItemKind.TRAILER ->
			backdrop != BackdropBehavior.BACKDROP_WITHOUT_BLUR || (item.itemBackdropImages.isEmpty() && item.parentBackdropImages.isEmpty())
		else -> true
	}

	fun clearActions() = _actions.clear()
	fun addAction(button: TextUnderButton) = _actions.add(button)
}
