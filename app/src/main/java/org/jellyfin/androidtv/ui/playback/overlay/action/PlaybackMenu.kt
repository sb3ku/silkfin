package org.jellyfin.androidtv.ui.playback.overlay.action

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.setPadding
import androidx.media3.ui.PlayerView
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.dp

private const val PANEL_WIDTH = 342
private const val PANEL_EDGE = 36

// Reserve only the part of the subtitle canvas under the end panel, including
// the gap beside it. Pillarboxed video can already have an inset on that side.
internal fun captionEndPadding(width: Int, gap: Int, panel: Int, saved: Int): Int =
	maxOf(saved, (panel - gap).coerceIn(0, width.coerceAtLeast(0) / 2))

internal data class PlaybackChoice(
	val title: String,
	val detail: String? = null,
	val selected: Boolean = false,
	val page: PlaybackMenu? = null,
	val adjust: (() -> PlaybackMenu)? = null,
	val select: () -> Unit = {},
)

internal data class PlaybackMenu(
	val title: String,
	val choices: List<PlaybackChoice>,
	val subtitle: String? = null,
	val refresh: (() -> List<PlaybackChoice>)? = null,
	val preferredFocus: Int? = null,
) {
	val initialFocus get() = preferredFocus?.takeIf { it in choices.indices } ?: choices.indexOfFirst { it.selected }.coerceAtLeast(0)
}

internal abstract class PlaybackMenuAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
	iconId: Int,
	title: String,
) : CustomAction(context, glue) {
	private var popup: Dialog? = null

	init {
		initializeWithIcon(iconId)
		setLabels(arrayOf(title))
	}

	abstract fun menu(controller: PlaybackController, context: Context): PlaybackMenu?

	@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
	final override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val menu = menu(playbackController, context) ?: return
		if (menu.choices.isEmpty() || popup?.isShowing == true) return
		val overlay = videoPlayerAdapter.leanbackOverlayFragment
		overlay.setFading(false)
		val video = playbackController.fragment?.view?.findViewById<PlayerView>(R.id.exoPlayerView)
		val peer = when (this) {
			is ClosedCaptionsAction -> audioMenu(playbackController)
			is SelectAudioAction -> captionMenu(playbackController, context)
			else -> null
		}?.takeIf { it.choices.isNotEmpty() }
		val captions = video?.subtitleView
		val originalEnd = captions?.paddingEnd ?: 0
		fun endInset(pixels: Int) {
			captions?.run { setPaddingRelative(paddingStart, paddingTop, pixels, paddingBottom) }
		}
		popup = PlaybackPicker(context, menu, video?.videoSurfaceView as? SurfaceView, peer).apply {
			setOnDismissListener {
				if (popup === this) {
					popup = null
					endInset(originalEnd)
					if (overlay.view != null) overlay.setFading(true)
				}
			}
			show()
			captions?.run {
				val position = IntArray(2)
				getLocationInWindow(position)
				val gap = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) position[0]
					else rootView.width - position[0] - width
				endInset(captionEndPadding(width, gap, (PANEL_WIDTH + PANEL_EDGE + 12).dp(context), originalEnd))
			}
		}
	}

	fun dismissPopup() {
		popup?.dismiss()
	}
}

/** Keep the player under the menu. A single dialog owns focus and Back for its subpages. */
private class PlaybackPicker(context: Context, private val root: PlaybackMenu, video: SurfaceView?, peer: PlaybackMenu?) : Dialog(context) {
	private val ivory = 0xfff9f8f3.toInt()
	private val muted = 0xffc7c7cf.toInt()
	private val charcoal = 0xff202126.toInt()
	private val padding = 12.dp(context)
	private val reduceMotion = SilkfinPrefs.reduceMotion(context)
	private val tabs = if (peer == null) emptyList() else if (root.title == "Audio") listOf(peer, root) else listOf(root, peer)
	private var page = root
	private val history = ArrayDeque<Pair<PlaybackMenu, Int>>()
	private val panel = LinearLayout(context).apply {
		orientation = LinearLayout.VERTICAL
	}

	init {
		requestWindowFeature(Window.FEATURE_NO_TITLE)
		setContentView(panel)
		window?.apply {
			setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
			setDimAmount(0.06f)
			if (reduceMotion) setWindowAnimations(0)
			setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
			attributes = attributes.apply { x = PANEL_EDGE.dp(context) }
			setLayout(PANEL_WIDTH.dp(context), WRAP_CONTENT)
		}
		panel.playbackGlass(window, video)
		panel.setPadding(padding)
		setCanceledOnTouchOutside(true)
		setOnKeyListener { _, key, event ->
			if (tabs.isNotEmpty() && history.isEmpty() && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) {
				val next = if (key == KeyEvent.KEYCODE_DPAD_LEFT) tabs.first() else tabs.last()
				if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && page !== next) render(next)
				return@setOnKeyListener true
			}
			if (key != KeyEvent.KEYCODE_BACK || history.isEmpty()) return@setOnKeyListener false
			if (event.action == KeyEvent.ACTION_UP) {
				val (parent, index) = history.removeLast()
				render(parent, index)
			}
			true
		}
		render(root)
	}

	private fun surface(color: Int, radius: Int) = GradientDrawable().apply {
		setColor(color)
		cornerRadius = radius.dp(context).toFloat()
	}

	private fun label(value: String, size: Float, color: Int = ivory, bold: Boolean = true) = TextView(context).apply {
		typeface = ResourcesCompat.getFont(context, if (bold) R.font.inter_600 else R.font.inter_400)
		textSize = size
		text = value
		setTextColor(color)
		maxLines = 2
		ellipsize = TextUtils.TruncateAt.END
	}

	private fun render(menu: PlaybackMenu, focused: Int = menu.initialFocus, animate: Boolean = true) {
		val showingTabs = tabs.isNotEmpty() && history.isEmpty()
		val fromLeft = showingTabs && menu === tabs.first() && page === tabs.last()
		page = menu
		panel.removeAllViews()
		setTitle(menu.title)
		val glyph = when (menu.title) {
			"Audio" -> R.drawable.wave_audio
			"Subtitles" -> R.drawable.wave_cc
			"Playback quality" -> R.drawable.wave_quality
			"More" -> R.drawable.wave_dots
			"Start over?" -> R.drawable.wave_restart
			else -> R.drawable.wave_left
		}
		panel.addView(LinearLayout(context).apply {
			gravity = Gravity.CENTER_VERTICAL
			setPadding(padding, padding, padding, padding)
			if (showingTabs) {
				for (tab in tabs) {
					val active = tab === menu
					addView(label(tab.title, 16f, if (active) ivory else muted).apply {
						val icon = if (tab === tabs.first()) R.drawable.wave_cc else R.drawable.wave_audio
						val drawable = androidx.core.content.ContextCompat.getDrawable(context, icon)?.mutate()
						drawable?.setBounds(0, 0, 18.dp(context), 18.dp(context))
						drawable?.setTint(if (active) ivory else muted)
						setCompoundDrawables(drawable, null, null, null)
						compoundDrawablePadding = 7.dp(context)
						gravity = Gravity.CENTER
						setPadding(padding, 8.dp(context), padding, 8.dp(context))
						if (active) background = surface(0x29f9f8f3, 18)
						isSelected = active
						setOnClickListener { if (!active) render(tab) }
						isFocusable = false
					}, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (tab === tabs.first()) 1.24f else 1f))
				}
			} else {
				addView(ImageView(context).apply {
					setImageResource(glyph)
					setColorFilter(ivory)
				}, 20.dp(context), 20.dp(context))
				addView(label(menu.title, 20f).apply {
					letterSpacing = -.025f
					setPadding(10.dp(context), 0, 0, 0)
				})
			}
		})
		menu.subtitle?.let {
			panel.addView(label(it, 13f, muted, false).apply { setPadding(padding, 0, padding, padding) })
		}
		val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
		val list = ScrollView(context).apply {
			isVerticalScrollBarEnabled = true
			isFocusable = false
			addView(rows, MATCH_PARENT, WRAP_CONTENT)
		}
		val maxHeight = (context.resources.displayMetrics.heightPixels * 0.62f).toInt()
		menu.choices.forEachIndexed { index, choice ->
			val row = choiceView(choice)
			row.setOnClickListener {
				if (choice.adjust != null) {
					render(choice.adjust(), index, animate = false)
				} else if (choice.page != null) {
					history.addLast(menu to index)
					render(choice.page)
				} else {
					dismiss()
					choice.select()
				}
			}
			rows.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
				topMargin = 3.dp(context)
			})
		}
		val width = View.MeasureSpec.makeMeasureSpec(PANEL_WIDTH.dp(context) - 2 * padding, View.MeasureSpec.EXACTLY)
		rows.measure(width, View.MeasureSpec.UNSPECIFIED)
		// Keep the tabs stationary when one track list is much shorter than the other.
		val listHeight = if (showingTabs) tabs.maxOf { it.choices.size } * 61.dp(context) else rows.measuredHeight
		panel.addView(list, MATCH_PARENT, minOf(maxHeight, listHeight))
		if (animate && !reduceMotion) {
			list.alpha = .57f
			val distance = 8.dp(context).toFloat()
			list.translationX = if (fromLeft) -distance else distance
			list.animate().alpha(1f).translationX(0f).setDuration(145L)
				.setInterpolator(DecelerateInterpolator()).start()
		}
		// Update only text in-place, preserving D-pad focus and scroll position.
		menu.refresh?.let { sample ->
			val tick = object : Runnable {
				override fun run() {
					if (!rows.isAttachedToWindow || !isShowing) return
					for ((i, choice) in sample().withIndex()) {
						val row = rows.getChildAt(i) as? LinearLayout ?: continue
						val column = row.getChildAt(0) as? LinearLayout ?: continue
						(column.getChildAt(0) as? TextView)?.text = choice.title
						(column.getChildAt(1) as? TextView)?.text = choice.detail
						row.contentDescription = listOfNotNull(choice.title, choice.detail).joinToString(", ")
					}
					rows.postDelayed(this, 1000)
				}
			}
			rows.post(tick)
		}
		val target = rows.getChildAt(focused)
		target.requestFocus()
		list.post {
			if (!list.isAttachedToWindow || page !== menu) return@post
			if (rows.findFocus() !== target) return@post
			list.scrollTo(0, target.top - (list.height - target.height) / 2)
		}
	}

	private fun choiceView(choice: PlaybackChoice) = LinearLayout(context).apply {
		gravity = Gravity.CENTER_VERTICAL
		isFocusable = true
		isClickable = true
		minimumHeight = 50.dp(context)
		val vertical = 10.dp(context)
		setPadding(padding, vertical, padding, vertical)
		val name = label(choice.title, 15f)
		val info = choice.detail?.let {
			label(it, 12f, muted, false).apply { setPadding(0, 3.dp(context), 0, 0) }
		}
		addView(LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			addView(name)
			if (info != null) addView(info)
		}, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
		val icon = when {
			choice.selected -> ImageView(context).apply { setImageResource(R.drawable.wave_check) }
			choice.page != null -> ImageView(context).apply { setImageResource(R.drawable.wave_right) }
			else -> null
		}
		if (icon != null) {
			icon.setColorFilter(ivory)
			addView(icon, LinearLayout.LayoutParams(17.dp(context), 17.dp(context)).apply {
				marginStart = 12.dp(context)
			})
		}
		contentDescription = listOfNotNull(choice.title, choice.detail, "Selected".takeIf { choice.selected }).joinToString(", ")
		background = surface(if (choice.selected) charcoal else Color.TRANSPARENT, 10)
		setOnFocusChangeListener { _, focused ->
			val ink = if (focused) charcoal else ivory
			if (!reduceMotion) {
				getChildAt(0).animate().translationX(if (focused) 4.dp(context).toFloat() else 0f).setDuration(145L).start()
			}
			(background as GradientDrawable).setColor(when {
				focused -> ivory
				choice.selected -> charcoal
				else -> Color.TRANSPARENT
			})
			name.setTextColor(ink)
			info?.setTextColor(if (focused) 0xff4a4b4d.toInt() else muted)
			icon?.setColorFilter(ink)
		}
	}
}
