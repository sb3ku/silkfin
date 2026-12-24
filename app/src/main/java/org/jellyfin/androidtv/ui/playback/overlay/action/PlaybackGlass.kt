package org.jellyfin.androidtv.ui.playback.overlay.action

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import androidx.core.graphics.createBitmap
import androidx.core.view.doOnDetach
import androidx.core.view.doOnPreDraw
import org.jellyfin.androidtv.util.dp

/** Native window blur where supported. Older Android TVs soften a single, tiny sample
 * of the underlying video locally when opening a menu, without polling during playback. */
internal fun View.playbackGlass(dialog: Window?, video: SurfaceView?) {
	val radius = 20.dp(context).toFloat()
	outlineProvider = object : ViewOutlineProvider() {
		override fun getOutline(view: View, outline: Outline) {
			outline.setRoundRect(0, 0, view.width, view.height, radius)
		}
	}
	clipToOutline = true
	fun tint(strong: Boolean) = GradientDrawable(GradientDrawable.Orientation.TL_BR,
		if (strong) intArrayOf(0xf128292e.toInt(), 0xf5111115.toInt())
		else intArrayOf(0xb3212328.toInt(), 0xd20d0d10.toInt())).apply {
		cornerRadius = radius
		setStroke(1.dp(context).coerceAtLeast(1), 0x22ffffff)
	}
	if (Build.VERSION.SDK_INT >= 31 && dialog?.windowManager?.isCrossWindowBlurEnabled == true) {
		dialog.setBackgroundBlurRadius(25.dp(context))
		background = tint(false)
		return
	}
	background = tint(true)
	if (Build.VERSION.SDK_INT < 26 || video == null) return
	doOnPreDraw {
		val flags = (video.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: return@doOnPreDraw
		if (flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return@doOnPreDraw
		if (!video.isAttachedToWindow || video.width == 0 || video.height == 0 || !video.holder.surface.isValid) return@doOnPreDraw
		val frame = video.holder.surfaceFrame
		val origin = IntArray(2).also(video::getLocationOnScreen)
		val position = IntArray(2).also(::getLocationOnScreen)
		val x = position[0] - origin[0]
		val y = position[1] - origin[1]
		val source = Rect(x * frame.width() / video.width, y * frame.height() / video.height,
			(x + width) * frame.width() / video.width, (y + height) * frame.height() / video.height)
		if (!source.intersect(frame) || source.isEmpty) return@doOnPreDraw
		val sample = createBitmap(18, (18 * height / width.coerceAtLeast(1)).coerceIn(4, 26))
		try {
			PixelCopy.request(video, source, sample, { status ->
				if (status == PixelCopy.SUCCESS && isAttachedToWindow) {
					val wash = BitmapDrawable(resources, sample).apply { isFilterBitmap = true }
					background = LayerDrawable(arrayOf(wash, tint(false)))
					doOnDetach { background = null }
				}
			}, handler)
		} catch (_: IllegalArgumentException) {
			// A stream switch can invalidate the surface before the copy starts.
		}
	}
}
