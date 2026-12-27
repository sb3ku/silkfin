package org.jellyfin.androidtv.ui.playback.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.size.Size
import coil3.toBitmap
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.compose.koinInject
import java.util.UUID
import kotlin.math.roundToInt

internal const val SCRUB_STEP = 10_000L

internal fun chapterAt(starts: List<Long>, position: Long): Int {
	val index = starts.binarySearch(position)
	return if (index >= 0) index else -index - 2
}

internal fun previewTimes(position: Long, duration: Long, interval: Long): List<Long?> =
	(-3..3).map { offset -> (position + interval * offset).takeIf { it in 0 until duration } }

internal data class SheetCell(val sheet: Int, val col: Int, val row: Int)

internal fun sheetCell(time: Long, interval: Int, columns: Int, rows: Int, count: Int = Int.MAX_VALUE): SheetCell? {
	if (time < 0 || interval <= 0 || columns <= 0 || rows <= 0) return null
	val tile = time / interval
	if (tile >= count) return null
	val sheet = tile / columns / rows
	return SheetCell(sheet.toInt(), (tile % columns).toInt(), (tile / columns % rows).toInt())
}

internal fun previewSourceId(source: String?, mediaSources: List<String?>, grids: Set<String>): UUID? {
	val explicit = source?.takeUnless { it.isBlank() } ?: mediaSources.singleOrNull()
	if (explicit != null) return explicit.toUUIDOrNull()
	return grids.singleOrNull()?.takeIf { mediaSources.size <= 1 }?.toUUIDOrNull()
}

/** Use the exact source's layout. Different cuts of a film may have entirely different times. */
internal class PreviewSource(item: BaseItemDto, source: String?) {
	val itemId = item.id
	val sourceId = previewSourceId(source, item.mediaSources.orEmpty().map { it.id }, item.trickplay.orEmpty().keys)
	val layout = sourceId?.let { id ->
		item.trickplay?.entries?.firstOrNull { it.key.toUUIDOrNull() == id }?.value?.values
			?.filter {
				it.thumbnailCount > 0 && it.interval > 0 && it.width in 1..4096 && it.height in 1..4096 &&
					it.tileWidth in 1..256 && it.tileHeight in 1..256 &&
					it.width * it.tileWidth <= 4096 && it.height * it.tileHeight <= 4096
			}?.minByOrNull { kotlin.math.abs(it.width - 320) }
	}
}

/** Decode the whole sprite once per visible sheet, not once for each of its seven visible frames. */
@Composable
private fun sheet(api: ApiClient, loader: ImageLoader, item: UUID, source: UUID, width: Int, index: Int): AsyncImagePainter.State {
	val context = LocalContext.current
	val request = remember(api, item, source, width, index) {
		val auth = AuthorizationHeaderBuilder.buildHeader(
			api.clientInfo.name, api.clientInfo.version, api.deviceInfo.id, api.deviceInfo.name, api.accessToken
		)
		ImageRequest.Builder(context).data(api.trickplayApi.getTrickplayTileImageUrl(
			itemId = item, width = width, index = index, mediaSourceId = source,
		)).httpHeaders(NetworkHeaders.Builder().set("Authorization", auth).build())
			.size(Size.ORIGINAL).build()
	}
	val state by rememberAsyncImagePainter(request, loader).state.collectAsState()
	return state
}

@Composable
private fun SpriteFrame(sheet: ImageBitmap, cell: SheetCell, width: Int, height: Int) {
	Canvas(Modifier.fillMaxSize()) {
		val frame = size.width / size.height
		val w = minOf(width, (height * frame).roundToInt()).coerceAtLeast(1)
		val h = minOf(height, (width / frame).roundToInt()).coerceAtLeast(1)
		val x = cell.col * width + (width - w) / 2
		val y = cell.row * height + (height - h) / 2
		drawImage(sheet, IntOffset(x, y), IntSize(w, h), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
	}
}

@Composable
internal fun SeekStrip(
	preview: PreviewSource,
	chapters: List<ChapterItemInfo>,
	current: Int,
	time: Long,
	duration: Long,
	modifier: Modifier,
) {
	val loader = koinInject<ImageLoader>()
	val api = koinInject<ApiClient>()
	val grid = preview.layout
	val cells = remember(preview, time, duration) {
		grid?.let {
			previewTimes(time, duration, maxOf(SCRUB_STEP, it.interval.toLong())).map { ms ->
				ms?.let { t -> sheetCell(t, it.interval, it.tileWidth, it.tileHeight, it.thumbnailCount) }
			}
		}.orEmpty()
	}
	val images = mutableMapOf<Int, ImageBitmap?>()
	val source = preview.sourceId
	val failed = mutableSetOf<Int>()
	if (grid != null && source != null) {
		for (index in cells.mapNotNull { it?.sheet }.distinct()) key(index) {
			val state = sheet(api, loader, preview.itemId, source, grid.width, index)
			if (state is AsyncImagePainter.State.Error) failed.add(index)
			images[index] = remember(state) { (state as? AsyncImagePainter.State.Success)?.result?.image?.toBitmap()?.asImageBitmap() }
		}
	}
	Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
		for (slot in -3..3) {
			val center = slot == 0
			val x = if (center) 0f else (if (slot > 0) 1 else -1) * (158f + (kotlin.math.abs(slot) - 1) * 128.5f)
			val cell = cells.getOrNull(slot + 3)
			val image = images[cell?.sheet]
			val valid = image != null && grid != null && cell != null &&
				(cell.col + 1) * grid.width <= image.width && (cell.row + 1) * grid.height <= image.height
			// Only fetch the chapter picture if no Trickplay image can serve this slot.
			val fallback = if (!valid && (grid == null || cell?.sheet in failed || image != null || (center && cell == null))) {
				val chapter = chapters.getOrNull(current + slot)
				remember(chapter, api) { chapter?.image?.getUrl(api, maxWidth = 480) }?.let {
					val painter = rememberAsyncImagePainter(it, loader)
					val state by painter.state.collectAsState()
					painter.takeIf { state is AsyncImagePainter.State.Success }
				}
			} else null
			if (!valid && fallback == null) continue
			val shape = RoundedCornerShape(6.dp)
			Box(Modifier.align(Alignment.BottomCenter).offset(x = x.dp, y = if (center) 0.dp else (-12).dp)
				.size(if (center) 177.dp else 121.dp, if (center) 77.dp else 52.dp)
				.graphicsLayer { alpha = when (kotlin.math.abs(slot)) { 3 -> .54f; 2 -> .75f; else -> 1f } }
				.clip(shape).background(Color(0xff17191d))
				.border(if (center) 2.dp else .75.dp, if (center) CinemaIvory else Color(0x18ffffff), shape),
				contentAlignment = Alignment.BottomCenter) {
				if (valid && image != null && cell != null && grid != null) {
					SpriteFrame(image, cell, grid.width, grid.height)
				} else if (fallback != null) {
					Image(fallback, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
				}
			}
		}
		// Keep the timestamp stable while the center sprite is loading or unavailable.
		Text(playerTime(time), Modifier.align(Alignment.TopCenter)
			.background(Color(0xe418191b), RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 2.dp),
			fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, fontWeight = FontWeight.SemiBold, color = CinemaIvory)
		Canvas(Modifier.fillMaxSize()) {
			drawRect(Brush.horizontalGradient(0.025f to Color.Transparent, .19f to Color.Black, .81f to Color.Black, .975f to Color.Transparent),
				blendMode = BlendMode.DstIn)
		}
	}
}
