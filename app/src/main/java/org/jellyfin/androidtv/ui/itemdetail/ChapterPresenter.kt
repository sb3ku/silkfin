package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.ChapterItemInfoBaseRowItem
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject

// Detect a fade to black conservatively. Never change chapter timing or select a different chapter.
internal inline fun blankChapter(sample: (x: Int, y: Int) -> Int): Boolean {
	for (y in 1..5) for (x in 1..9) {
		val rgb = sample(x, y)
		if ((rgb shr 16 and 255) > 18 || (rgb shr 8 and 255) > 18 || (rgb and 255) > 18) return false
	}
	return true
}

class ChapterPresenter(private val media: BaseItemDto) : DetailCardPresenter<ChapterItemInfo>() {
	override fun bind(item: Any?) = (item as? ChapterItemInfoBaseRowItem)?.chapterInfo

	@Composable
	override fun Card(item: ChapterItemInfo, focused: Boolean) {
		val context = LocalContext.current
		val api = koinInject<ApiClient>()
		val loader = koinInject<ImageLoader>()
		val frame = remember(item, api) {
			ImageRequest.Builder(context).data(item.image?.getUrl(api, maxWidth = 640)).allowHardware(false).build()
		}
		val painter = rememberAsyncImagePainter(frame, loader)
		val state by painter.state.collectAsState()
		val fallback = remember(state) {
			val bitmap = (state as? AsyncImagePainter.State.Success)?.result?.image?.toBitmap()
			if (bitmap == null) state is AsyncImagePainter.State.Error
			else blankChapter { x, y -> bitmap.getPixel(bitmap.width * x / 10, bitmap.height * y / 6) }
		}
		val shape = RoundedCornerShape(8.dp)
		val time = TimeUtils.formatMillis(item.startPositionTicks.ticks.inWholeMilliseconds)
		Column(Modifier.width(202.dp)) {
			Box(Modifier.size(202.dp, 114.dp).clip(shape).background(Color(0xff242429))
				.border(if (focused) 2.dp else .6.dp, if (focused) CinemaIvory else Color(0x20ffffff), shape),
				contentAlignment = Alignment.Center) {
				if (fallback || item.image == null) {
					val artwork = media.cinemaCardImage(true)
					if (artwork == null) Text(time, fontSize = 15.sp, color = CinemaIvory)
					else Image(rememberAsyncImagePainter(artwork.getUrl(api, maxWidth = 640), loader),
						null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
				} else Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			}
			Text(
				listOfNotNull(time, item.name).joinToString("  ·  "),
				Modifier.padding(top = 7.dp).then(if (focused) Modifier.basicMarquee() else Modifier),
				maxLines = 1, overflow = TextOverflow.Ellipsis, color = CinemaIvory, fontSize = 12.sp,
			)
		}
	}
}
