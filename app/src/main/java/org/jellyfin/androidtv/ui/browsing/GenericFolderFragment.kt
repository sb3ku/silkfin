// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.browsing

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RelativeLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.querying.GetSpecialsRequest
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.databinding.EnhancedDetailBrowseBinding
import org.jellyfin.androidtv.ui.itemdetail.detailNumber
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.util.dp
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest

class GenericFolderFragment : EnhancedBrowseFragment() {
	companion object {
		private val showSpecialViewTypes = setOf(
			BaseItemKind.COLLECTION_FOLDER,
			BaseItemKind.FOLDER,
			BaseItemKind.USER_VIEW,
			BaseItemKind.CHANNEL_FOLDER_ITEM,
		)
	}

	private var initialEpisodeSelected = false

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		if (mFolder.type != BaseItemKind.SEASON) return
		val screen = EnhancedDetailBrowseBinding.bind(view)
		val context = view.context
		view.setBackgroundResource(R.drawable.detail_season_scrim)
		screen.clock.homeButton.isVisible = false
		screen.title.apply {
			typeface = ResourcesCompat.getFont(context, R.font.inter_700)
			setTextColor(context.getColor(R.color.cinema_ivory))
			letterSpacing = -.035f
			textSize = 29f
		}
		screen.summary.apply {
			typeface = ResourcesCompat.getFont(context, R.font.inter_400)
			setTextColor(context.getColor(R.color.cinema_text))
			updateLayoutParams { width = 428.dp(context) }
			textSize = 14f
			maxLines = 2
			setLineSpacing(3.dp(context).toFloat(), 1f)
		}
		val first = Button(context).apply {
			isVisible = false
			setText(R.string.detail_first_episode)
			setBackgroundResource(R.drawable.movie_detail_action)
			setTextColor(context.getColorStateList(R.drawable.button_default_text))
			setPadding(16.dp(context), 0, 16.dp(context), 0)
			typeface = ResourcesCompat.getFont(context, R.font.inter_600)
			textSize = 13f
			isAllCaps = false
			stateListAnimator = null
		}
		screen.root.addView(first, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 34.dp(context)).apply {
			addRule(RelativeLayout.BELOW, screen.infoRow.id)
			addRule(RelativeLayout.ALIGN_START, screen.title.id)
			topMargin = 72.dp(context)
		})
		mSelectedListener.registerListener { _, selected, holder, row ->
			val episode = (selected as? BaseRowItem)?.baseItem
			val grid = (holder as? ListRowPresenter.ViewHolder)?.gridView
			val adapter = (row as? ListRow)?.adapter as? ItemRowAdapter
			if (episode?.type != BaseItemKind.EPISODE || row != mRowsAdapter[0] || grid == null || adapter == null) {
				first.isVisible = false
				return@registerListener
			}
			screen.title.text = listOfNotNull(episode.detailNumber(), episode.name).joinToString("  ·  ")
			first.isVisible = adapter.size() > 1
			first.setOnClickListener {
				grid.selectedPosition = 0
				grid.requestFocus()
			}
			// A restored selection or a user moving the remote always wins over our initial default.
			if (!initialEpisodeSelected) {
				initialEpisodeSelected = true
				val episodes = adapter.map { (it as? BaseRowItem)?.baseItem }
				val inProgress = episodes.indexOfFirst { it.canPlay() && (it?.userData?.playbackPositionTicks ?: 0L) > 0L }
				val target = if (inProgress >= 0) inProgress else episodes.indexOfFirst { it.canPlay() && it?.userData?.played == false }
				if (target > 0) grid.post {
					if (grid.isAttachedToWindow && grid.selectedPosition == 0 && mCurrentRow == row && target < adapter.size())
						grid.selectedPosition = target
				}
			}
		}
	}

	override fun setupQueries(rowLoader: RowLoader) {
		if ((mFolder.childCount == null || mFolder.childCount == 0) && !setOf(
				BaseItemKind.CHANNEL,
				BaseItemKind.CHANNEL_FOLDER_ITEM,
				BaseItemKind.USER_VIEW,
				BaseItemKind.COLLECTION_FOLDER,
			).contains(mFolder.type)
		) return

		if (showSpecialViewTypes.contains(mFolder.type)) {
			if (mFolder.type != BaseItemKind.CHANNEL_FOLDER_ITEM) {
				val resume = GetItemsRequest(
					fields = ItemRepository.itemFields,
					parentId = mFolder.id,
					limit = 50,
					filters = setOf(ItemFilter.IS_RESUMABLE),
					sortBy = setOf(ItemSortBy.DATE_PLAYED),
					sortOrder = setOf(SortOrder.DESCENDING),
				)
				mRows.add(BrowseRowDef(getString(R.string.lbl_continue_watching), resume, 0))
			}

			val latest = GetItemsRequest(
				fields = ItemRepository.itemFields,
				parentId = mFolder.id,
				limit = 50,
				filters = setOf(ItemFilter.IS_UNPLAYED),
				sortBy = setOf(ItemSortBy.DATE_CREATED),
				sortOrder = setOf(SortOrder.DESCENDING),
			)
			mRows.add(BrowseRowDef(getString(R.string.lbl_latest), latest, 0))
		}

		val byName = GetItemsRequest(
			fields = ItemRepository.itemFields,
			parentId = mFolder.id,
		)
		val header = when (mFolder.type) {
			BaseItemKind.SEASON -> mFolder.name
			else -> getString(R.string.lbl_by_name)
		}

		mRows.add(BrowseRowDef(header, byName, 100))

		if (mFolder.type == BaseItemKind.SEASON) {
			val specials = GetSpecialsRequest(mFolder.id)
			mRows.add(BrowseRowDef(getString(R.string.lbl_specials), specials))

			val seriesId = mFolder.seriesId ?: mFolder.parentId
			if (seriesId != null) {
				val otherSeasons = GetItemsRequest(
					fields = ItemRepository.itemFields,
					parentId = seriesId,
					includeItemTypes = setOf(BaseItemKind.SEASON),
					excludeItemIds = setOf(mFolder.id),
				)
				mRows.add(BrowseRowDef(getString(R.string.lbl_seasons), otherSeasons, 100))

				val series = GetItemsRequest(
					fields = ItemRepository.itemFields,
					ids = setOf(seriesId),
				)
				mRows.add(BrowseRowDef(getString(R.string.lbl_series), series, 100))
			}
		}

		rowLoader.loadRows(mRows)
	}
}
