// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.presentation

import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.leanback.widget.RowPresenter
import org.jellyfin.androidtv.data.model.InfoItem
import org.jellyfin.androidtv.ui.DetailRowView
import org.jellyfin.androidtv.ui.home.movieIntro
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.ui.itemdetail.bindCredits
import org.jellyfin.androidtv.ui.itemdetail.bindMovie
import org.jellyfin.androidtv.ui.itemdetail.prepareMovieRow
import org.jellyfin.androidtv.ui.itemdetail.usesCinemaDetails
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.InfoLayoutHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class MyDetailsOverviewRowPresenter(
	private val markdownRenderer: MarkdownRenderer,
) : RowPresenter() {
	class ViewHolder(
		private val detailRowView: DetailRowView,
		private val markdownRenderer: MarkdownRenderer,
	) : RowPresenter.ViewHolder(detailRowView), KoinComponent {
		private val navigation by inject<NavigationRepository>()
		private val binding get() = detailRowView.binding

		fun setItem(row: MyDetailsOverviewRow) {
			setTitle(row.item.name)

			if (row.item.usesCinemaDetails()) {
				binding.bindMovie(row, navigation)
			} else {
				InfoLayoutHelper.addInfoRow(view.context, row.item, row.item.mediaSources?.getOrNull(row.selectedMediaSourceIndex), binding.fdMainInfoRow, false)
				binding.fdGenreRow.text = row.item.genres?.joinToString("   ·   ")
				binding.fdGenreRow.isVisible = !binding.fdGenreRow.text.isNullOrBlank()

				bindFact(binding.infoTitle1, binding.infoValue1, row.infoItem1)
				bindFact(binding.infoTitle2, binding.infoValue2, row.infoItem2)
				bindFact(binding.infoTitle3, binding.infoValue3, row.infoItem3)
				binding.facts.isVisible = binding.infoValue1.isVisible || binding.infoValue2.isVisible || binding.infoValue3.isVisible
				binding.fdSummaryText.maxLines = 4
			}

			binding.mainImage.isVisible = row.imageDrawable != null
			binding.mainImage.load(row.imageDrawable, null, null, 1.0, 0)
			setSummary(row.summary)

			binding.fdButtonRow.removeAllViews()
			for (button in row.actions) {
				val parent = button.parent
				if (parent is ViewGroup) parent.removeView(button)

				binding.fdButtonRow.addView(button)
			}
		}

		private fun bindFact(label: TextView, value: TextView, info: InfoItem?) {
			label.text = info?.label
			value.text = info?.value
			label.isVisible = !info?.value.isNullOrBlank()
			value.isVisible = label.isVisible
		}

		fun setTitle(title: String?) {
			binding.fdTitle.text = title
		}

		fun setSummary(summary: String?) {
			binding.fdSummaryText.isVisible = !summary.isNullOrBlank()
			val full = summary?.let { markdownRenderer.toMarkdownSpanned(it) }
			val item = (row as? MyDetailsOverviewRow)?.item
			val intro = if (item?.type == BaseItemKind.MOVIE && !full.isNullOrBlank())
				movieIntro(item.originalTitle ?: item.name, item.productionYear, full.toString()) else null
			binding.fdSummaryText.expandedText = full.takeIf { intro != null && it.toString() != intro }
			binding.fdSummaryText.text = intro ?: full
			binding.fdReadMore.isVisible = false
			if (binding.fdMovieHeader.isVisible && binding.fdSummaryText.isVisible) {
				binding.fdSummaryText.doOnLayout { binding.fdReadMore.isVisible = it.isFocusable }
			}
		}

		fun setInfoValue3(text: String?) {
			val overview = row as? MyDetailsOverviewRow
			if (overview?.item?.type == BaseItemKind.EPISODE) binding.bindCredits(overview, text)
			else binding.infoValue3.text = text
		}
	}

	var viewHolder: ViewHolder? = null
		private set

	init {
		syncActivatePolicy = SYNC_ACTIVATED_CUSTOM
	}

	override fun createRowViewHolder(parent: ViewGroup): ViewHolder {
		val view = DetailRowView(parent.context).apply {
			binding.fdMovieHeader.prepareMovieRow(parent)
			// Leanback wraps the row to its longest text child without a minimum width.
			minimumWidth = parent.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
		}
		viewHolder = ViewHolder(view, markdownRenderer)
		return viewHolder!!
	}

	override fun onBindRowViewHolder(viewHolder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(viewHolder, item)
		if (item !is MyDetailsOverviewRow) return
		if (viewHolder !is ViewHolder) return

		viewHolder.setItem(item)
	}

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit
}
