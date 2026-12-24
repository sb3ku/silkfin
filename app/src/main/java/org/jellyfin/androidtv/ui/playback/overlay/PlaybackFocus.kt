package org.jellyfin.androidtv.ui.playback.overlay

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.leanback.R as Leanback
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.dp

/** Mirror Leanback's accessible name without replacing its D-pad focus or seek listeners. */
internal class PlaybackFocus(private val root: View) : View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalFocusChangeListener {
	private val context = root.context
	private val ivory = 0xfff9f8f3.toInt()
	private val ring = GradientDrawable().apply {
		shape = GradientDrawable.OVAL
		setColor(android.graphics.Color.TRANSPARENT)
		setStroke(2.dp(context), ivory)
	}
	private val label = TextView(context).apply {
		setTextColor(ivory)
		typeface = ResourcesCompat.getFont(context, R.font.inter_600)
		textSize = 15f
		maxLines = 1
		ellipsize = TextUtils.TruncateAt.END
		importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
	}
	private var focused: View? = null

	init {
		val dock = root.findViewById<View>(Leanback.id.secondary_controls_dock)
		(dock?.parent as? RelativeLayout)?.addView(label, RelativeLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
		).apply {
			addRule(RelativeLayout.END_OF, dock.id)
			addRule(RelativeLayout.START_OF, Leanback.id.current_time)
			addRule(RelativeLayout.CENTER_VERTICAL)
			marginStart = 20.dp(context)
			marginEnd = 16.dp(context)
		})
		root.addOnAttachStateChangeListener(this)
	}

	override fun onViewAttachedToWindow(view: View) {
		view.viewTreeObserver.addOnGlobalFocusChangeListener(this)
		onGlobalFocusChanged(null, view.findFocus())
	}

	override fun onViewDetachedFromWindow(view: View) {
		view.viewTreeObserver.removeOnGlobalFocusChangeListener(this)
		onGlobalFocusChanged(focused, null)
	}

	override fun onGlobalFocusChanged(old: View?, next: View?) {
		focused?.overlay?.remove(ring)
		focused = next?.takeIf { it.id == Leanback.id.button && it === root.findFocus() }
		val button = focused
		label.text = button?.contentDescription
		if (button == null) return
		val size = minOf(button.width, button.height, 48.dp(context))
		val x = (button.width - size) / 2
		val y = (button.height - size) / 2
		ring.setBounds(x, y, x + size, y + size)
		button.overlay.add(ring)
	}

	fun refreshLabel() {
		val name = focused?.contentDescription
		if (label.text != name && focused != null) label.text = name
	}
}
