package org.jellyfin.androidtv.ui.requests

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.*

internal val LocalRequestProgress = compositionLocalOf { RequestProgress() }

internal data class DownloadBadge(val status: String, val downloadPercent: Int?)

internal data class RequestProgress(private val rows: List<Row>? = null) {
	internal data class Row(val id: Int, val type: String, val tmdbId: Int, val is4k: Boolean, val badge: DownloadBadge)

	// Return display data only. A background refresh must never change which actions are offered.
	fun resolve(item: RequestTitle): DownloadBadge {
		if (item.status != "Processing" && item.status != "Partial") return DownloadBadge(item.status, null)
		if (rows == null) return DownloadBadge(item.status, item.downloadPercent)
		val latest = rows.firstOrNull {
			it.type == item.type && it.tmdbId == item.tmdbId && (if (item.id != null) it.id == item.id else !it.is4k)
		}?.badge ?: return DownloadBadge(item.status, null)
		return when (latest.status) {
			"Available" -> DownloadBadge("Available", null)
			"Processing", "Partial" -> latest
			else -> DownloadBadge(item.status, null)
		}
	}
}

internal fun JsonObject.downloadPercent(): Int? =
	(get("downloadPercent") as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..100 }

internal fun JsonObject.requestProgress() = RequestProgress(getValue("items").jsonArray.mapNotNull { entry ->
	val row = entry as? JsonObject ?: return@mapNotNull null
	fun value(key: String) = row[key] as? JsonPrimitive
	RequestProgress.Row(
		id = value("id")?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null,
		type = value("type")?.contentOrNull?.takeIf { it == "movie" || it == "tv" } ?: return@mapNotNull null,
		tmdbId = value("tmdbId")?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null,
		is4k = value("is4k")?.booleanOrNull ?: return@mapNotNull null,
		badge = DownloadBadge(value("status")?.contentOrNull.orEmpty(), row.downloadPercent()),
	)
})

@Composable
internal fun rememberRequestProgress(client: RequestsClient, origin: RequestPage): RequestProgress {
	val owner = LocalLifecycleOwner.current
	var progress by remember(client, origin) { mutableStateOf(RequestProgress()) }
	LaunchedEffect(client, owner, origin) {
		owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (isActive) {
				delay(15_000)
				progress = try {
					client.progress(origin)
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) {
					// Clear stale percentages and retry quietly without disturbing navigation.
					RequestProgress(emptyList())
				}
			}
		}
	}
	return progress
}
