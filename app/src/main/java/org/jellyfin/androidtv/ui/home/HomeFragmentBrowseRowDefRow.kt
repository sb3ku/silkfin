// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.home

import android.content.Context
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.querying.GetUserViewsRequest
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.model.api.MediaType
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class HomeFragmentBrowseRowDefRow(
	private val browseRowDef: BrowseRowDef
) : HomeFragmentRow, KoinComponent {
	internal val shelf get() = if (browseRowDef.headerText.orEmpty().startsWith(BECAUSE)) BECAUSE else browseRowDef.headerText.orEmpty()
	internal var onContinueHold: ((org.jellyfin.androidtv.ui.itemhandling.BaseRowItem) -> Unit)? = null
	private val userPreferences by inject<UserPreferences>()

	override fun addToRowsAdapter(context: Context, cardPresenter: CardPresenter, rowsAdapter: MutableObjectAdapter<Row>) {
		val header = HeaderItem(when (browseRowDef.headerText) {
			context.getString(R.string.lbl_continue_watching) -> "Continue Watching"
			context.getString(R.string.lbl_next_up) -> "Up Next"
			else -> browseRowDef.headerText
		})
		val preferParentThumb = userPreferences[UserPreferences.seriesThumbnailsEnabled]

		val shelf = when {
			this.shelf == NEW_EPISODES || browseRowDef.queryType == QueryType.NextUp || browseRowDef.resumeQuery?.mediaTypes?.contains(MediaType.VIDEO) == true ->
				CardPresenter(false, ImageType.THUMB, 109, true, cinemaShelf = true)
			browseRowDef.queryType == QueryType.Items || browseRowDef.queryType == QueryType.LatestItems ->
				CardPresenter(true, ImageType.POSTER, 150, false, cinemaShelf = true)
			else -> cardPresenter
		}
		val rowAdapter = when (browseRowDef.queryType) {
			QueryType.Items -> CinemaLibraryAdapter(context, browseRowDef.query, browseRowDef.chunkSize, shelf, rowsAdapter)
			QueryType.NextUp -> ItemRowAdapter(context, browseRowDef.nextUpQuery, preferParentThumb, shelf, rowsAdapter)
			QueryType.LatestItems -> ItemRowAdapter(context, browseRowDef.latestItemsQuery, preferParentThumb, shelf, rowsAdapter)
			QueryType.Views -> ItemRowAdapter(context, GetUserViewsRequest, cardPresenter, rowsAdapter)
			QueryType.SimilarSeries -> ItemRowAdapter(context, browseRowDef.similarQuery, QueryType.SimilarSeries, cardPresenter, rowsAdapter)
			QueryType.SimilarMovies -> ItemRowAdapter(context, browseRowDef.similarQuery, QueryType.SimilarMovies, cardPresenter, rowsAdapter)
			QueryType.LiveTvChannel -> ItemRowAdapter(context, browseRowDef.tvChannelQuery, 40, cardPresenter, rowsAdapter)
			QueryType.LiveTvProgram -> ItemRowAdapter(context, browseRowDef.programQuery, cardPresenter, rowsAdapter)
			QueryType.LiveTvRecording -> ItemRowAdapter(context, browseRowDef.recordingQuery, browseRowDef.chunkSize, cardPresenter, rowsAdapter)
			QueryType.Resume -> if (browseRowDef.resumeQuery.mediaTypes?.contains(MediaType.VIDEO) == true) {
				shelf.onHold = onContinueHold
				HomeResumeAdapter(context, browseRowDef, shelf, rowsAdapter)
			} else ItemRowAdapter(context, browseRowDef.resumeQuery, browseRowDef.chunkSize, browseRowDef.preferParentThumb, browseRowDef.isStaticHeight, shelf, rowsAdapter)
			else -> ItemRowAdapter(context, browseRowDef.query, browseRowDef.chunkSize, browseRowDef.preferParentThumb, browseRowDef.isStaticHeight, shelf, rowsAdapter, browseRowDef.queryType)
		}

		rowAdapter.setReRetrieveTriggers(browseRowDef.changeTriggers)
		val row = ListRow(header, rowAdapter)
		rowAdapter.setRow(row)
		rowAdapter.Retrieve()
		rowsAdapter.add(row)
	}
}
