package org.jellyfin.androidtv.ui.home

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.PresenterSelector
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.shelfScale
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.settings.spacing
import org.jellyfin.sdk.model.api.BaseItemKind
import kotlin.math.roundToInt

// The rail already decoded the visible posters. Binding them directly avoids
// starting a separate Compose tree per poster in a single Leanback layout.
internal class PreviewPosterSelector(
	val posters: PreviewPosters<Bitmap>,
	private val normal: CardPresenter,
) : PresenterSelector() {
	private val ready = object : Presenter() {
		override fun onCreateViewHolder(parent: ViewGroup) = Poster(FrameLayout(parent.context))

		override fun onBindViewHolder(holder: ViewHolder, item: Any?) {
			val row = item as BaseRowItem
			(holder as Poster).bind(row, posters[row.baseItem])
		}

		override fun onUnbindViewHolder(holder: ViewHolder) = (holder as Poster).bind(null, null)
	}

	override fun getPresenters(): Array<Presenter> = arrayOf(normal, ready)

	override fun getPresenter(item: Any?): Presenter {
		val media = (item as? BaseRowItem)?.baseItem
		return if (item !is CinemaVersions && media != null &&
			(media.type == BaseItemKind.MOVIE || media.type == BaseItemKind.SERIES) && posters[media] != null
		) ready else normal
	}

	private inner class Poster(private val card: FrameLayout) : Presenter.ViewHolder(card) {
		private val context = card.context
		private val density = context.resources.displayMetrics.density
		private fun px(dp: Float) = (dp * density).roundToInt()
		private val image = ImageView(context)
		private val outline = GradientDrawable().apply { cornerRadius = 8f * density }
		private val reduced = SilkfinPrefs.reduceMotion(context)
		private var year: TextView? = null
		private var current: BaseRowItem? = null

		init {
			val scale = shelfScale(context.spacing())
			card.isFocusable = true
			card.isFocusableInTouchMode = true
			card.clipToOutline = true
			card.background = GradientDrawable().apply {
				setColor(0xff1d1d21.toInt())
				cornerRadius = 8f * density
			}
			card.foreground = outline
			image.scaleType = ImageView.ScaleType.CENTER_CROP
			card.addView(image, px(126f * scale), px(189f * scale))
			card.setOnLongClickListener {
				val item = current ?: return@setOnLongClickListener false
				val hold = normal.onHold ?: return@setOnLongClickListener false
				hold(item)
				true
			}
			card.setOnFocusChangeListener { _, focused -> style(focused, !reduced && posters.animateFocus(focused)) }
		}

		private fun style(focused: Boolean, animate: Boolean) {
			outline.setStroke(px(if (focused) 1.4f else .6f).coerceAtLeast(1),
				if (focused) CinemaIvory.toArgb() else 0x17ffffff)
			val scale = if (focused && !reduced) 1.026f else 1f
			image.animate().cancel()
			if (animate) image.animate().scaleX(scale).scaleY(scale).setDuration(if (focused) 230L else 170L).start()
			else {
				image.scaleX = scale
				image.scaleY = scale
			}
		}

		fun bind(row: BaseRowItem?, bitmap: Bitmap?) {
			current = row
			val media = row?.baseItem
			image.setImageBitmap(bitmap)
			style(card.isFocused, false)
			val label = media?.takeIf { it.type == BaseItemKind.SERIES }?.productionYear?.toString()
			card.contentDescription = if (media == null) null else listOfNotNull(
				media.name, label, "Hold OK for options".takeIf { normal.onHold != null },
			).joinToString(". ")
			if (label != null && year == null) {
				year = TextView(context).apply {
					setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
					typeface = ResourcesCompat.getFont(context, R.font.inter_600)
					setTextColor(CinemaIvory.toArgb())
					importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
					includeFontPadding = false
					setPadding(px(6f), px(3f), px(6f), px(3f))
					background = GradientDrawable().apply {
						setColor(0xe0141519.toInt())
						cornerRadius = 5f * density
					}
					card.addView(this, FrameLayout.LayoutParams(-2, -2).apply {
						setMargins(px(7f), px(7f), 0, 0)
					})
				}
			}
			year?.text = label
			year?.visibility = if (label == null) View.GONE else View.VISIBLE
		}
	}
}
