package org.jellyfin.androidtv.ui.itemdetail

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.text.format.Formatter
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.databinding.DialogMovieRemovalBinding
import org.jellyfin.androidtv.ui.base.OkHold
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.inject
import java.time.Instant
import kotlin.coroutines.resume

@Serializable
internal class RemovalReply(
	val ready: Boolean? = null,
	val itemId: String? = null,
	val title: String? = null,
	val year: Int? = null,
	val hasRequest: Boolean? = null,
	val sizeBytes: Long? = null,
	val ticket: String? = null,
	val ok: Boolean? = null,
	val reason: String? = null,
)

private class RemovalDeclined(val reason: String?) : Exception()

/** Keep both tickets local to this interaction. A cancelled review never advances the protocol. */
internal suspend fun removeMovie(
	movie: BaseItemDto,
	request: suspend (step: String, ticket: String?) -> RemovalReply,
	review: suspend (preview: RemovalReply) -> Unit,
) {
	check(movie.type == BaseItemKind.MOVIE && movie.canDelete == true)
	check(!movie.name.isNullOrBlank() && movie.productionYear != null)
	val preview = request("Preview", null)
	if (preview.ready == false) throw RemovalDeclined(preview.reason)
	check(preview.ready == true && preview.itemId?.toUUIDOrNull() == movie.id)
	check(preview.title == movie.name && preview.year == movie.productionYear)
	check(preview.hasRequest != null && (preview.sizeBytes ?: 0L) > 0L && !preview.ticket.isNullOrBlank())

	val confirmation = request("Confirm", preview.ticket)
	if (confirmation.ready == false) throw RemovalDeclined(confirmation.reason)
	check(confirmation.ready == true && !confirmation.ticket.isNullOrBlank() && confirmation.ticket != preview.ticket)
	check(confirmation.itemId == preview.itemId && confirmation.title == preview.title && confirmation.year == preview.year)
	check(confirmation.sizeBytes == preview.sizeBytes && confirmation.hasRequest == preview.hasRequest)
	review(preview)

	val result = request("Execute", confirmation.ticket)
	if (result.ok == false) throw RemovalDeclined(result.reason)
	check(result.ok == true)
}

internal fun FullDetailsFragment.requestMovieRemoval(movie: BaseItemDto) {
	if (!isResumed || movieRemoval?.isActive == true) return
	val sessions by inject<SessionRepository>()
	val users by inject<UserRepository>()
	val servers by inject<ServerRepository>()
	val api by inject<ApiClient>()
	val refresh by inject<DataRefreshService>()
	val session = sessions.currentSession.value
	val context = requireContext()
	val dialog = MovieRemovalDialog(context, movie)

	fun validSelection(): Boolean =
		isResumed && dialog.isShowing && session != null && sessions.state.value == SessionRepositoryState.READY &&
			sessions.currentSession.value === session && users.currentUser.value?.id == session.userId &&
			servers.currentServer.value?.id == session.serverId && !api.baseUrl.isNullOrBlank() &&
			session.accessToken.isNotBlank() && api.accessToken == session.accessToken &&
			(movie.serverId == null || movie.serverId?.toUUIDOrNull() == session.serverId) &&
			mBaseItem?.id == movie.id && mBaseItem.type == BaseItemKind.MOVIE && mBaseItem.canDelete == true &&
			mBaseItem.name == movie.name && mBaseItem.productionYear == movie.productionYear

	movieRemoval = viewLifecycleOwner.lifecycleScope.launch {
		val operation = coroutineContext.job
		dialog.setOnCancelListener { operation.cancel() }
		dialog.show()
		var executing = false
		fun failed(reason: String? = null) {
			val fallback = if (executing) R.string.movie_removal_unknown else R.string.movie_removal_unavailable
			Toast.makeText(context, reason?.takeIf { it.isNotBlank() } ?: context.getString(fallback), Toast.LENGTH_LONG).show()
		}

		try {
			removeMovie(movie, request = { step, ticket ->
				check(validSelection())
				executing = step == "Execute"
				val reply = withContext(Dispatchers.IO) {
					val response = api.request(
						HttpMethod.POST, "/Btr/Removal/$step",
						queryParameters = buildMap {
							put("itemId", movie.id.toString())
							if (ticket != null) put("ticket", ticket)
						},
					)
					check(response.status in 200..299)
					Json.decodeFromString<RemovalReply>(response.body.decodeToString())
				}
				check(validSelection())
				reply
			}, review = dialog::review)
		} catch (error: CancellationException) {
			if (executing) failed()
			throw error
		} catch (error: RemovalDeclined) {
			failed(error.reason)
			return@launch
		} catch (_: Exception) {
			// A timeout after Execute is ambiguous. Never retry it or fall back to Jellyfin deletion.
			failed()
			return@launch
		} finally {
			dialog.dismiss()
		}

		refresh.lastDeletedItemId = movie.id
		refresh.lastLibraryChange = Instant.now()
		val navigation = navigationRepository.value
		if (!navigation.goBack()) navigation.navigate(Destinations.home)
		Toast.makeText(context, context.getString(R.string.movie_removal_done, movie.name), Toast.LENGTH_LONG).show()
	}
}

/** TV and people keep their existing Jellyfin-only scope and never use Radarr removal. */
internal fun FullDetailsFragment.requestScopedDeletion(item: BaseItemDto) {
	val (action, scope) = item.deletionScope() ?: return
	if (!isResumed || movieRemoval?.isActive == true) return
	val sessions by inject<SessionRepository>()
	val users by inject<UserRepository>()
	val api by inject<ApiClient>()
	val refresh by inject<DataRefreshService>()
	val session = sessions.currentSession.value ?: return
	val title = listOfNotNull(item.detailEyebrow(), item.name, item.productionYear?.toString()).joinToString("  ·  ")
	val dialog = MovieRemovalDialog(requireContext(), item)
	movieRemoval = viewLifecycleOwner.lifecycleScope.launch {
		val operation = coroutineContext.job
		dialog.setOnCancelListener { operation.cancel() }
		try {
			dialog.show()
			dialog.reviewLocal(action, title, getString(scope))
			if (!isResumed || !dialog.isShowing || sessions.currentSession.value !== session ||
				sessions.state.value != SessionRepositoryState.READY || users.currentUser.value?.id != session.userId ||
				api.accessToken != session.accessToken || session.accessToken.isBlank() ||
				(item.serverId != null && item.serverId?.toUUIDOrNull() != session.serverId) ||
				mBaseItem.id != item.id || mBaseItem.type != item.type || mBaseItem.name != item.name ||
				mBaseItem.deletionScope() != item.deletionScope()) return@launch
			deleteItem(api, item, refresh, navigationRepository.value)
		} finally {
			dialog.dismiss()
		}
	}
}

private class MovieRemovalDialog(context: Context, movie: BaseItemDto) : Dialog(context) {
	private val binding = DialogMovieRemovalBinding.inflate(layoutInflater)
	private var hold: OkHold? = null
	private var commit: (() -> Unit)? = null

	init {
		requestWindowFeature(Window.FEATURE_NO_TITLE)
		setContentView(binding.root)
		window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
		setCanceledOnTouchOutside(false)
		if (movie.type == BaseItemKind.MOVIE) {
			binding.phase.setText(R.string.movie_remove_everywhere)
			binding.movie.text = context.getString(R.string.movie_removal_title, movie.name, movie.productionYear)
			binding.message.setText(R.string.movie_removal_checking)
		}
		binding.cancel.setOnClickListener { cancel() }
		val trash = context.getDrawable(R.drawable.btr_status_deleted)?.mutate()
		trash?.setBounds(0, 0, 15.dp(context), 15.dp(context))
		binding.proceed.setCompoundDrawablesRelative(trash, null, null, null)
		binding.proceed.setOnFocusChangeListener { _, focused -> if (!focused) resetHold() }
		setOnShowListener {
			window?.setLayout(464.dp(context), ViewGroup.LayoutParams.WRAP_CONTENT)
			binding.cancel.requestFocus()
		}
	}

	suspend fun reviewLocal(action: Int, title: String, effects: String) {
		binding.phase.setText(R.string.detail_manage)
		binding.proceed.setText(action)
		binding.movie.text = title
		binding.message.text = effects
		awaitHold(R.string.detail_delete_running)
	}

	suspend fun review(preview: RemovalReply) {
		val effect = if (preview.hasRequest == true) R.string.movie_removal_request else R.string.movie_removal_no_request
		val size = Formatter.formatShortFileSize(context, checkNotNull(preview.sizeBytes))
		binding.message.text = context.getString(R.string.movie_removal_effects, size, context.getString(effect))
		awaitHold(R.string.movie_removal_running)
	}

	private suspend fun awaitHold(runningLabel: Int) = suspendCancellableCoroutine<Unit> { continuation ->
		binding.cancel.requestFocus()
		binding.instructions.isVisible = true
		binding.proceed.isVisible = true
		commit = {
			if (continuation.isActive) {
				setCancelable(false)
				binding.proceed.isVisible = false
				binding.instructions.isVisible = false
				binding.cancel.isVisible = false
				binding.message.setText(runningLabel)
				continuation.resume(Unit)
			}
		}
	}

	private fun resetHold() {
		hold?.cancel()
		hold = null
		binding.proceed.removeCallbacks(tick)
		binding.proceed.background.level = 0
		binding.hint.setText(R.string.movie_removal_hold)
	}

	// Draw from the remote's monotonic clock. Neither animation completion nor a click commits.
	private val tick = object : Runnable {
		override fun run() {
			val current = hold ?: return
			val elapsed = SystemClock.uptimeMillis() - current.downTime
			if (elapsed !in 0L until OkHold.ExpireMs || !binding.proceed.hasWindowFocus() || !binding.proceed.hasFocus()) {
				resetHold()
				return
			}
			binding.proceed.background.level = (10_000 * elapsed / OkHold.DurationMs).coerceAtMost(10_000L).toInt()
			if (elapsed >= OkHold.DurationMs) {
				binding.hint.setText(R.string.movie_removal_release)
				binding.proceed.postDelayed(this, OkHold.ExpireMs - elapsed)
			} else binding.proceed.postOnAnimation(this)
		}
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (!hasFocus) resetHold()
	}

	override fun onStop() {
		commit = null
		resetHold()
		super.onStop()
	}

	override fun dispatchKeyEvent(event: KeyEvent): Boolean {
		if (!binding.proceed.hasFocus() || !OkHold.accepts(event.keyCode)) {
			if (hold != null) resetHold()
			return super.dispatchKeyEvent(event)
		}
		if (commit == null || !binding.proceed.hasWindowFocus() || event.isCanceled ||
			SystemClock.uptimeMillis() - event.downTime !in 0L until OkHold.ExpireMs) {
			resetHold()
			return true
		}
		when (event.action) {
			KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
				resetHold()
				hold = OkHold(event.keyCode, event.deviceId, event.downTime)
				tick.run()
			}
			KeyEvent.ACTION_UP -> {
				val valid = hold?.release(event.keyCode, event.deviceId, event.downTime, event.eventTime, event.isCanceled)
				resetHold()
				if (valid == true) {
					val action = commit
					commit = null
					action?.invoke()
				}
			}
			else -> resetHold()
		}
		return true
	}
}
