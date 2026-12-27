package org.jellyfin.androidtv.ui.presentation

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.RowHeaderPresenter
import androidx.leanback.widget.RowHeaderView
import androidx.leanback.widget.RowPresenter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.dp
import kotlin.math.roundToInt

internal const val SHELF_HEADER_DP = 33.5f
internal const val SHELF_GAP_DP = 60

// The first Home shelf may contain posters if Continue Watching is empty or reordered.
// Only the short, wide cards leave extra room for the feature above the shelf.
internal fun shelfTopDp(wide: Boolean, fontScale: Float): Float =
	if (wide) (326f - 32f * (fontScale - 1f)).coerceIn(289f, 326f) else 289f

/** Keep the same shelf origin as focus moves between the spotlight and the rows. */
internal class CinemaShelfPresenter @JvmOverloads constructor(
	private val startPadding: Int = 16,
	private val headerPadding: Int = startPadding,
	private val gap: Int = 12,
	private val bottomPadding: Int = 50,
	private val library: Boolean = false,
) : ListRowPresenter(FocusHighlight.ZOOM_FACTOR_SMALL, false) {
	init {
		shadowEnabled = false
		enableChildRoundedCorners(false)
		headerPresenter = ShelfHeader().apply { setNullItemVisibilityGone(true) }
	}

	override fun isUsingDefaultShadow() = false
	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit

	override fun initializeRowViewHolder(holder: RowPresenter.ViewHolder) {
		super.initializeRowViewHolder(holder)
		val header = holder.headerViewHolder.view
		(header.parent as? View)?.setPadding(headerPadding.dp(header.context), 0, 0, 0)
		(holder as ViewHolder).gridView.apply {
			// Inserts otherwise restart at zero alpha when replacing a loaded sidebar preview.
			if (library) itemAnimator = null
			// Leanback zooms the holder around its center. Allow the edges to extend into the gap.
			clipChildren = false
			setHorizontalSpacing(gap.dp(context))
		}
		alignCards(holder)
	}

	// Leanback reapplies its own horizontal and vertical padding in both callbacks.
	override fun onRowViewSelected(holder: RowPresenter.ViewHolder, selected: Boolean) {
		super.onRowViewSelected(holder, selected)
		alignCards(holder)
	}

	override fun onRowViewExpanded(holder: RowPresenter.ViewHolder, expanded: Boolean) {
		super.onRowViewExpanded(holder, expanded)
		alignCards(holder)
	}

	private fun alignCards(holder: RowPresenter.ViewHolder) {
		(holder as ViewHolder).gridView.apply {
			setPadding(startPadding.dp(context), 0, 28.dp(context), this@CinemaShelfPresenter.bottomPadding.dp(context))
		}
	}

	private class ShelfHeader : RowHeaderPresenter() {
		override fun onCreateViewHolder(parent: ViewGroup): RowHeaderPresenter.ViewHolder {
			val header = RowHeaderView(parent.context).apply {
				typeface = ResourcesCompat.getFont(context, R.font.inter_600)
				textSize = 17.5f
				letterSpacing = -0.035f
				setTextColor(0xFFF9F8F3.toInt())
				includeFontPadding = false
				gravity = Gravity.CENTER_VERTICAL
				setSingleLine()
				val density = resources.displayMetrics.density
				setHeight((SHELF_HEADER_DP * density).roundToInt())
				setPadding(0, 0, 0, (11.5f * density).roundToInt())
				val arrow = context.getDrawable(R.drawable.wave_right)?.mutate()?.apply {
					val side = (14f * density).roundToInt()
					setBounds(0, 0, side, side)
					setTint(0xFFC8C8CA.toInt())
				}
				compoundDrawablePadding = (5.5f * density).roundToInt()
				setCompoundDrawablesRelative(null, null, arrow, null)
			}
			return RowHeaderPresenter.ViewHolder(header)
		}

		override fun onSelectLevelChanged(holder: RowHeaderPresenter.ViewHolder) = Unit
	}
}
