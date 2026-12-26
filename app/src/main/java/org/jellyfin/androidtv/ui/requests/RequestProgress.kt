package org.jellyfin.androidtv.ui.requests

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.*
import java.util.Locale

internal val LocalRequestProgress = compositionLocalOf { RequestProgress() }

internal data class DownloadBadge(
	val status: String, val downloadPercent: Int?, val etaSeconds: Int? = null,
	val remainingBytes: Long? = null, val transferState: String? = null,
) {
	val stateLabel get() = transferState?.let(transferLabels::get)

	fun transferLabel(): String? {
		if (status != "Processing" && status != "Partial") return null
		stateLabel?.let { return it }
		val left = remainingBytes ?: return null
		if (left == 0L) return "Waiting for import"
		// Seerr reports remaining bytes and time for one active file. This is an estimate,
		// not an instantaneous speed or a total for all seasons.
		val speed = etaSeconds?.takeIf { it > 0 }?.let { "~${sizeLabel(left.toDouble() / it)}/s  ·  " }.orEmpty()
		return "$speed${sizeLabel(left.toDouble())} left"
	}
}

private val transferLabels = mapOf(
	"queued" to "In download queue", "paused" to "Download paused", "stalled" to "Download stalled",
	"attention" to "Check download client", "import" to "Waiting for import",
)

private val transferUnits = listOf("B", "KB", "MB", "GB", "TB")

private fun sizeLabel(bytes: Double): String {
	var amount = bytes
	var index = 0
	while (amount >= 1000 && index < transferUnits.lastIndex) {
		amount /= 1000
		index++
	}
	return String.format(Locale.ENGLISH, if (index == 0) "%.0f %s" else "%.1f %s", amount, transferUnits[index])
}

internal fun JsonObject.remainingBytes() = (get("remainingBytes") as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

internal fun JsonObject.transferState() = (get("transferState") as? JsonPrimitive)?.contentOrNull?.takeIf(transferLabels::containsKey)

internal fun JsonObject.etaSeconds() = (get("etaSeconds") as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..2_592_000 }

internal fun etaLabel(seconds: Int?): String? {
	if (seconds == null || seconds !in 1..2_592_000) return null
	val minutes = (seconds + 59) / 60
	return when {
		minutes < 60 -> "~$minutes min left"
		minutes < 1440 -> "~${minutes / 60}h ${minutes % 60}m left"
		else -> "~${minutes / 1440}d ${minutes / 60 % 24}h left"
	}
}

internal enum class ActivityFilter(val label: String, val filter: String? = null) {
	All("All"), Completed("Completed", "completed"), Processing("Processing", "processing"), Failed("Failed", "failed");

	fun matches(status: String) = when (this) {
		All -> true
		Completed -> status == "Available"
		Processing -> status == "Processing" || status == "Partial"
		Failed -> status == "Failed"
	}
}

internal data class RequestProgress(private val rows: List<Row>? = null) {
	internal data class Row(val id: Int, val type: String, val tmdbId: Int, val is4k: Boolean, val badge: DownloadBadge)

	// Progress is per transfer. Never average unrelated downloads or count the same file twice.
	fun activeDownloads(): List<Int> = rows.orEmpty().asSequence()
		.filter { ActivityFilter.Processing.matches(it.badge.status) && it.badge.transferState == null &&
			it.badge.remainingBytes != 0L && it.badge.downloadPercent in 0..99 }
		.distinctBy { Triple(it.type, it.tmdbId, it.is4k) }
		.mapNotNull { it.badge.downloadPercent }
		.toList()

	// Track pending approvals that move to a new state while Activity is open. No cached
	// management rights travel with a changed card. Opening it fetches fresh details.
	fun activityCard(item: RequestTitle): RequestTitle {
		if (item.id == null) return item
		val latest = rows?.firstOrNull {
			it.id == item.id && it.type == item.type && it.tmdbId == item.tmdbId
		}?.badge ?: return item
		if (latest.status == item.status || latest.status !in statuses) return item
		return item.copy(
			status = latest.status, downloadPercent = null, etaSeconds = null, remainingBytes = null, transferState = null,
			canManage = false, canCancel = false, canDeleteRequest = false, canRemoveFromRadarr = false,
		)
	}

	// Return display data only. A background refresh must never change which actions are offered.
	fun resolve(item: RequestTitle): DownloadBadge {
		if (item.status != "Processing" && item.status != "Partial") return DownloadBadge(item.status, null)
		if (rows == null) return DownloadBadge(item.status, item.downloadPercent, item.etaSeconds, item.remainingBytes, item.transferState)
		val latest = rows.firstOrNull {
			it.type == item.type && it.tmdbId == item.tmdbId && (if (item.id != null) it.id == item.id else !it.is4k)
		}?.badge ?: return DownloadBadge(item.status, null)
		return when (latest.status) {
			"Available", "Failed", "Blocked", "Declined" -> DownloadBadge(latest.status, null)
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
		badge = DownloadBadge(value("status")?.contentOrNull.orEmpty(), row.downloadPercent(), row.etaSeconds(), row.remainingBytes(), row.transferState()),
	)
})

@Composable
internal fun rememberRequestProgress(client: RequestsClient, origin: RequestPage, revision: Int, immediate: Boolean): RequestProgress {
	val owner = LocalLifecycleOwner.current
	var progress by remember(client, origin, revision) { mutableStateOf(RequestProgress()) }
	LaunchedEffect(client, owner, origin, revision, immediate) {
		owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			if (!immediate) delay(15_000)
			while (isActive) {
				progress = try {
					client.progress(origin)
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) {
					// Clear stale percentages and retry quietly without disturbing navigation.
					RequestProgress(emptyList())
				}
				delay(15_000)
			}
		}
	}
	return progress
}

// Cache only active IDs, scoped to this server and profile. Never announce an existing library on first sign-in.
internal fun RequestTitle.noticeKey() = "$id/$type/$tmdbId"

@Composable
internal fun RequestNotices(client: RequestsClient, notify: (String) -> Unit) {
	val owner = LocalLifecycleOwner.current
	val context = androidx.compose.ui.platform.LocalContext.current
	LaunchedEffect(client, owner) {
		val prefs = context.getSharedPreferences("silkfin_request_state", android.content.Context.MODE_PRIVATE)
		val key = client.listKey
		owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (isActive) {
				try {
					val last = prefs.getLong("$key/last", 0)
					val now = System.currentTimeMillis()
					if (now - last !in 0L..59_999L) {
						val list = client.items(null, RequestPage()).items
						val waiting = prefs.getStringSet(key, emptySet()).orEmpty()
						val ready = list.filter { it.status == "Available" && it.noticeKey() in waiting }
						val failed = list.filter { it.status == "Failed" && it.noticeKey() in waiting }
						val pending = list.filter { it.status in setOf("Processing", "Partial", "Pending") }.mapTo(mutableSetOf()) { it.noticeKey() }
						prefs.edit().putStringSet(key, pending).putLong("$key/last", now).apply()
						if (failed.isNotEmpty()) notify(if (failed.size == 1) "Request failed  ·  ${failed.first().title}" else "${failed.size} requests failed")
						if (ready.isNotEmpty()) notify(if (ready.size == 1) "Now available  ·  ${ready.first().title}" else "${ready.size} requests are now available")
					}
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) {
					// Keep the last successful snapshot when the companion is offline.
				}
				delay(60_000)
			}
		}
	}
}
