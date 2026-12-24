package org.jellyfin.androidtv.ui.settings

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.dp
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal fun waitForPin(attempts: Int): Long = when {
	attempts < 5 -> 0L
	attempts < 10 -> 30_000L
	else -> 300_000L
}

// The verifier is useful only with this installation's non-exported Keystore key.
// A missing key after backup/restore never counts as a successful verification.
internal object ParentalControls {
	private const val ALIAS = "silkfin.parent.v1"
	private const val VERIFIER = "verifier"
	fun configured(context: Context) = SilkfinPrefs.device(context).contains(VERIFIER)

	private fun sign(digits: ByteArray, create: Boolean): ByteArray {
		val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
		val secret = store.getKey(ALIAS, null) as? SecretKey ?: run {
			check(create)
			KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
				init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build())
			}.generateKey()
		}
		return Mac.getInstance("HmacSHA256").apply { init(secret) }.doFinal(digits)
	}

	fun disable(context: Context): Boolean {
		val prefs = SilkfinPrefs.device(context)
		if (SilkfinPrefs.kids(context)) return false
		return prefs.edit().remove(VERIFIER).remove("attempts").remove("until").commit()
	}

	@JvmStatic
	fun guardAction(context: Context, action: Runnable) { guard(context) { action.run() } }

	fun guard(context: Context, action: () -> Unit): Dialog? {
		if (SilkfinPrefs.kids(context)) {
			Toast.makeText(context, "Exit Kids mode first", Toast.LENGTH_SHORT).show()
			return null
		}
		if (!configured(context)) {
			action()
			return null
		}
		return prompt(context, false, action)
	}

	fun unlock(context: Context, action: () -> Unit): Dialog? {
		if (!SilkfinPrefs.kids(context)) {
			action()
			return null
		}
		return prompt(context, false) {
			if (SilkfinPrefs.device(context).edit().remove("child").commit()) action()
		}
	}

	fun prompt(context: Context, create: Boolean, action: () -> Unit): Dialog {
		val prefs = SilkfinPrefs.device(context)
		val session = SilkfinPrefs.current()
		val dialog = Dialog(context, android.R.style.Theme_Material_Dialog_NoActionBar)
		val digits = ByteArray(6)
		var count = 0
		var confirm: ByteArray? = null
		val panel = LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			gravity = Gravity.CENTER
			setPadding(24.dp(context), 22.dp(context), 24.dp(context), 22.dp(context))
			background = GradientDrawable().apply {
				setColor(0xff19191b.toInt())
				cornerRadius = 19.dp(context).toFloat()
				setStroke(1.dp(context), 0x32ffffff)
			}
		}
		fun label(size: Float, color: Int) = TextView(context).also {
			it.setTextColor(color)
			it.textSize = size
			it.gravity = Gravity.CENTER
			panel.addView(it, LinearLayout.LayoutParams(300.dp(context), (size.toInt() + 14).dp(context)))
		}
		val heading = label(20f, 0xfffaf7ee.toInt())
		val progress = label(19f, 0xfffaf7ee.toInt())
		val hint = label(13f, 0xffcecbc5.toInt())
		hint.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
		fun update(message: String = "") {
			heading.text = when {
				!create -> "Enter your PIN"
				confirm == null -> "Create a six-digit PIN"
				else -> "Confirm your PIN"
			}
			progress.text = "●   ".repeat(count) + "○   ".repeat(6 - count)
			progress.contentDescription = "$count of 6 digits entered"
			hint.text = message.ifBlank { "Use the remote or number keys" }
		}
		fun input(code: Int) {
			if (!dialog.isShowing || session != SilkfinPrefs.current()) {
				dialog.dismiss()
				return
			}
			when (code) {
				-2 -> { dialog.cancel(); return }
				-1 -> { if (count > 0) digits[--count] = 0; update(); return }
			}
			val now = System.currentTimeMillis()
			val wait = prefs.getLong("until", 0L) - now
			if (wait > 0) { update("Try again in ${(wait + 999) / 1000} seconds"); return }
			digits[count++] = code.toByte()
			if (count < digits.size) { update(); return }
			count = 0
			try {
				val token = sign(digits, create && !configured(context))
				if (create) {
					val prior = confirm
					if (prior == null) {
						confirm = token
						update()
						return
					}
					if (!MessageDigest.isEqual(prior, token)) {
						confirm = null
						update("PINs did not match. Start again.")
						return
					}
					check(prefs.edit().putString(VERIFIER, Base64.encodeToString(token, Base64.NO_WRAP))
						.remove("until").remove("attempts").commit())
				} else {
					val expected = Base64.decode(checkNotNull(prefs.getString(VERIFIER, null)), Base64.NO_WRAP)
					if (!MessageDigest.isEqual(expected, token)) {
						val attempts = prefs.getInt("attempts", 0) + 1
						val delay = waitForPin(attempts)
						check(prefs.edit().putInt("attempts", attempts).putLong("until", now + delay).commit())
						update(if (delay > 0) "Try again in ${delay / 1000} seconds" else "Incorrect PIN")
						return
					}
					prefs.edit().remove("attempts").remove("until").apply()
				}
			} catch (_: Exception) {
				update("PIN unavailable. Check TV storage.")
				return
			} finally { digits.fill(0) }
			dialog.dismiss()
			action()
		}
		for (numbers in listOf(listOf(1,2,3), listOf(4,5,6), listOf(7,8,9), listOf(-2,0,-1))) {
			val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
			panel.addView(row)
			for (code in numbers) {
				val button = Button(context).apply {
					text = when (code) { -2 -> "Cancel"; -1 -> "Erase"; else -> code.toString() }
					setAllCaps(false)
					textSize = if (code < 0) 13f else 17f
					setBackgroundResource(R.drawable.movie_detail_action)
					setTextColor(context.getColorStateList(R.drawable.button_default_text))
					setOnClickListener { input(code) }
					setPadding(0, 0, 0, 0)
				}
				row.addView(button, LinearLayout.LayoutParams(88.dp(context), 42.dp(context)).apply {
					val gap = 4.dp(context)
					setMargins(gap, gap, gap, gap)
				})
			}
		}
		dialog.window?.apply {
			setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
			addFlags(WindowManager.LayoutParams.FLAG_SECURE)
			setDimAmount(.8f)
		}
		dialog.setContentView(panel)
		dialog.setOnDismissListener { digits.fill(0); confirm?.fill(0) }
		dialog.setOnKeyListener { _, key, event ->
			val code = when (key) {
				in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> key - KeyEvent.KEYCODE_0
				in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> key - KeyEvent.KEYCODE_NUMPAD_0
				KeyEvent.KEYCODE_DEL -> -1
				else -> return@setOnKeyListener false
			}
			if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) input(code)
			true
		}
		update()
		dialog.show()
		return dialog
	}
}

@Composable
internal fun rememberAdminGuard(): (() -> Unit) -> Unit {
	val context = LocalContext.current
	val active = remember(context) { arrayOfNulls<Dialog>(1) }
	DisposableEffect(active) { onDispose { active[0]?.dismiss() } }
	return { action ->
		if (active[0]?.isShowing != true) active[0] = ParentalControls.guard(context, action)
	}
}
