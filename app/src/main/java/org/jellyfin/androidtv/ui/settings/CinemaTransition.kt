package org.jellyfin.androidtv.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import java.util.UUID
import kotlin.math.roundToInt

/** A short-lived, in-memory snapshot of the selected card, scoped to this profile. */
internal object CinemaTransition {
	private data class Poster(val id: UUID, val user: String, val at: Long, val bounds: Rect, val image: Bitmap)
	private var pending: Poster? = null

	fun capture(view: View, id: UUID) {
		pending = null
		val user = SilkfinPrefs.current() ?: return
		if (!view.isShown || view.width <= 0 || view.height <= 0 || SilkfinPrefs.reduceMotion(view.context)) return
		val point = IntArray(2)
		view.getLocationOnScreen(point)
		val bounds = Rect(point[0], point[1], point[0] + view.width, point[1] + view.height)
		val scale = minOf(1f, 360f / view.width, 480f / view.height)
		val image = runCatching {
			val bitmap = Bitmap.createBitmap((view.width * scale).roundToInt(), (view.height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
			view.draw(Canvas(bitmap).apply { scale(scale, scale) })
			bitmap
		}.getOrNull() ?: return // A hardware-only image may not support software drawing.
		val poster = Poster(id, user, SystemClock.uptimeMillis(), bounds, image)
		pending = poster
		android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (pending === poster) pending = null }, 1500)
	}

	@JvmStatic
	fun enter(root: ViewGroup, id: UUID?) {
		val poster = pending ?: return
		pending = null
		if (poster.id != id || SilkfinPrefs.reduceMotion(root.context)) return
		root.post {
			if (!root.isAttachedToWindow || root.width == 0 || root.height == 0 ||
				poster.user != SilkfinPrefs.current() || SystemClock.uptimeMillis() - poster.at > 1500) return@post
			val point = IntArray(2)
			root.getLocationOnScreen(point)
			val card = ImageView(root.context).apply {
				setImageBitmap(poster.image)
				scaleType = ImageView.ScaleType.CENTER_CROP
				importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
			}
			root.overlay.add(card)
			val r = poster.bounds.apply { offset(-point[0], -point[1]) }
			fun frame(t: Float) {
				fun blend(start: Int, end: Int) = (start + (end - start) * t).roundToInt()
				card.layout(blend(r.left, 0), blend(r.top, 0), blend(r.right, root.width), blend(r.bottom, root.height))
				card.alpha = ((1f - t) * 1.65f).coerceIn(0f, 1f)
			}
			frame(0f)
			ValueAnimator.ofFloat(0f, 1f).apply {
				duration = 315L
				interpolator = DecelerateInterpolator(1.35f)
				addUpdateListener { if (root.isAttachedToWindow) frame(it.animatedValue as Float) else cancel() }
				addListener(object : AnimatorListenerAdapter() {
					override fun onAnimationEnd(animation: Animator) {
						root.overlay.remove(card)
						card.setImageDrawable(null)
					}
				})
				start()
			}
		}
	}
}
