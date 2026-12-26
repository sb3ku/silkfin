package org.jellyfin.androidtv.ui.itemdetail

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.setPadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

// Keep the viewer's choice across a detail round trip, even if a new season was added.
internal fun List<BaseItemDto>.startingSeason(chosen: UUID?, next: BaseItemDto?): BaseItemDto? =
	firstOrNull { it.id == chosen }
		?: firstOrNull { it.id == next?.seasonId }
		?: firstOrNull { it.indexNumber != null && it.indexNumber == next?.parentIndexNumber }
		?: firstOrNull { it.indexNumber != 0 }
		?: firstOrNull()

internal fun FullDetailsFragment.showSeasonPicker(
	seasons: List<BaseItemDto>, selected: BaseItemDto, choose: (BaseItemDto) -> Unit,
) {
	val context = requireContext()
	val lifecycle = viewLifecycleOwner.lifecycle
	val sheet = Dialog(context)
	sheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
	sheet.window?.apply {
		setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
		if (SilkfinPrefs.reduceMotion(context)) setWindowAnimations(0)
	}
	val face = ResourcesCompat.getFont(context, R.font.inter_600)
	val stack = LinearLayout(context).apply {
		orientation = LinearLayout.VERTICAL
		setPadding(16.dp(context))
	}
	stack.addView(TextView(context).apply {
		setText(R.string.detail_library_seasons)
		setTextColor(context.getColor(R.color.cinema_ivory))
		typeface = face
		textSize = 16f
		setPadding(10.dp(context))
	})
	val scroll = ScrollView(context).apply {
		setBackgroundResource(R.drawable.movie_removal_panel)
		addView(stack)
	}
	sheet.setContentView(scroll)
	var active: Button? = null
	for (season in seasons) {
		val button = Button(context).apply {
			isAllCaps = false
			gravity = Gravity.START or Gravity.CENTER_VERTICAL
			typeface = face
			textSize = 14f
			text = season.seasonLabel()
			setTextColor(context.getColorStateList(R.drawable.button_default_text))
			setBackgroundResource(R.drawable.movie_detail_action)
			stateListAnimator = null
			setPadding(15.dp(context), 8.dp(context), 15.dp(context), 8.dp(context))
			minHeight = 38.dp(context)
			if (season.id == selected.id) {
				active = this
				isSelected = true
				val check = context.getDrawable(R.drawable.wave_check)?.mutate()
				check?.setBounds(0, 0, 17.dp(context), 17.dp(context))
				setCompoundDrawablesRelative(null, null, check, null)
				compoundDrawableTintList = textColors
			}
			setOnClickListener {
				sheet.dismiss()
				if (isResumed) choose(season)
			}
		}
		stack.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
			topMargin = 5.dp(context)
		})
	}
	val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) sheet.dismiss() }
	lifecycle.addObserver(observer)
	sheet.setOnDismissListener { lifecycle.removeObserver(observer) }
	sheet.show()
	sheet.window?.setLayout(300.dp(context), ViewGroup.LayoutParams.WRAP_CONTENT)
	active?.requestFocus()
}
