package org.jellyfin.androidtv.ui.home

import android.graphics.Bitmap
import androidx.compose.ui.platform.LocalContext
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.ui.settings.spacing
import org.jellyfin.androidtv.ui.presentation.shelfScale
import org.jellyfin.androidtv.ui.shared.toolbar.RailFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaDrawer
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaPage
import org.jellyfin.androidtv.ui.shared.toolbar.RailTarget
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.ui.shared.toolbar.libraryTitle
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.*
import org.koin.compose.koinInject
import timber.log.Timber

// Sample only the tiny copy. Backdrops can be hardware bitmaps on the TV.
private fun ambientColor(image: ImageBitmap): Color {
	val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), 12, 8, true)
		.copy(Bitmap.Config.ARGB_8888, false) ?: return CinemaNight
	val pixels = IntArray(96)
	small.getPixels(pixels, 0, 12, 0, 0, 12, 8)
	return artworkTint(pixels)
}

internal fun artworkTint(pixels: IntArray): Color {
	// Split warm and cool highlights before averaging. Complementary hues otherwise wash to grey.
	val bands = Array(6) { FloatArray(4) }
	for (pixel in pixels) {
		val c = Color(pixel)
		val high = maxOf(c.red, c.green, c.blue)
		val low = minOf(c.red, c.green, c.blue)
		val chroma = high - low
		if (chroma < .08f || c.alpha < .5f) continue
		val hue = when (high) {
			c.red -> (c.green - c.blue) / chroma + 6f
			c.green -> (c.blue - c.red) / chroma + 2f
			else -> (c.red - c.green) / chroma + 4f
		}
		val band = bands[(hue + .5f).toInt() % 6]
		val weight = chroma * c.alpha
		band[0] += weight
		band[1] += (c.red - low) * weight
		band[2] += (c.green - low) * weight
		band[3] += (c.blue - low) * weight
	}
	val dominant = bands.maxBy { it[0] }
	val peak = maxOf(dominant[1], dominant[2], dominant[3])
	if (peak <= 0f) return CinemaNight
	val strength = .13f * (dominant[0] / (pixels.size * .06f)).coerceAtMost(1f)
	return Color(
		.027f + strength * dominant[1] / peak,
		.031f + strength * dominant[2] / peak,
		.043f + strength * dominant[3] / peak,
	)
}

internal val LocalHomeTint = compositionLocalOf { mutableStateOf(CinemaNight) }

internal data class HomeStage(val row: BaseRowItem?, val header: BaseItemDto?, val image: ImageBitmap?)

// Keep the last complete pair while the remote crosses a shelf. A slow or absent
// image must never delay an action, or put another film's art behind a new title.
@Composable
internal fun rememberHomeStage(row: BaseRowItem?, header: BaseItemDto?, feature: Boolean): HomeStage {
	val item = header ?: row?.baseItem
	val context = LocalContext.current
	val reduced = SilkfinPrefs.reduceMotion(context)
	val hide = item?.let { SilkfinPrefs.hideEpisode(context, it) } == true
	val service = koinInject<BackgroundService>()
	val owner = LocalLifecycleOwner.current
	LaunchedEffect(item?.id, owner, hide) {
		owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			service.setBackground(item)
		}
	}
	val frame by service.currentFrame.collectAsState()
	val matched = frame.id == item?.id && item != null
	val ready = matched || item == null || reduced || hide || feature || header != null
	var expired by remember(item?.id) { mutableStateOf(false) }
	LaunchedEffect(item?.id, ready) {
		if (!ready) {
			kotlinx.coroutines.delay(190)
			expired = true
		}
	}
	val target = HomeStage(row, header, frame.image.takeIf { matched && !hide })
	var previous by remember(feature, owner) { mutableStateOf<HomeStage?>(null) }
	if (!ready && !expired) previous?.let { return it }
	SideEffect { previous = target }
	return target
}

@Composable
internal fun CinemaBackdrop(stage: HomeStage, drawer: CinemaDrawer, feature: Boolean, covered: Boolean, allowPreview: Boolean) {
	val item = stage.header
	val context = LocalContext.current
	val reduced = SilkfinPrefs.reduceMotion(context)
	val adaptive = SilkfinPrefs.adaptive(context)
	val service = koinInject<BackgroundService>()
	val background = stage.image
	val blur by service.blurBackground.collectAsState()
	val tint by produceState(CinemaNight, background, adaptive) {
		val image = background
		value = if (!adaptive || image == null) CinemaNight else withContext(Dispatchers.Default) {
			try { ambientColor(image) } catch (_: RuntimeException) { CinemaNight }
		}
	}
	val ambient by animateColorAsState(tint, tween(if (reduced || covered) 0 else 225), label = "Ambient color")
	val shared = LocalHomeTint.current
	SideEffect { shared.value = ambient }
	val motion = if (reduced) 0 else 210
	val wide = drawer == CinemaDrawer.Closed
	val sub = drawer == CinemaDrawer.Genres
	val featured = wide && feature
	val artWidth = if (featured) 960 else LIBRARY_WIDTH
	val left = if (featured) 0 else LIBRARY_LEFT
	val artLeft = animateDpAsState(left.dp, tween(motion), label = "Artwork position")
	val artTop = animateDpAsState(if (featured) 0.dp else (-12).dp, tween(motion), label = "Artwork top")
	val frameWidth by animateDpAsState(artWidth.dp, tween(motion), label = "Artwork width")
	val clear = CinemaNight.copy(alpha = 0f)
	Box(Modifier.fillMaxSize().background(CinemaNight)) {
		// Keep the previous frame underneath until the new one covers it. Crossfading both
		// alpha channels at once creates a dark pulse between bright images.
		AnimatedContent(background, modifier = Modifier.fillMaxSize(), transitionSpec = {
			// The rail is already fading the same image. Never run two full-screen
			// blends on top of each other for that first frame.
			val duration = if (reduced || (covered && initialState == null)) 0 else if (featured) 235 else 185
			(if (targetState == null) fadeIn(snap()) togetherWith fadeOut(tween(duration))
			else fadeIn(tween(duration)) togetherWith fadeOut(snap(delayMillis = duration))).using(null)
		}, label = "Feature artwork") { image ->
			if (image != null) {
				val zoom = remember(image) { Animatable(1f) }
				LaunchedEffect(image, featured, reduced) {
					if (reduced) zoom.snapTo(1f)
					else if (featured) zoom.animateTo(1.03f, tween(23000, easing = LinearEasing))
					else if (zoom.value != 1f) zoom.animateTo(1f, tween(motion))
				}
				Image(
					image, null, contentScale = ContentScale.Crop,
					// AnimatedContent passes the full window's minimum size. Release it
					// before sizing the artwork or the same image gets cropped twice.
					modifier = Modifier.wrapContentSize(Alignment.TopStart).size(736.dp, 414.dp)
						.graphicsLayer {
							val scale = frameWidth.value / 736f * zoom.value
							translationX = (artLeft.value + (frameWidth - 736.dp) / 2f).toPx() - size.width * (zoom.value - 1f) * .18f
							translationY = (artTop.value + (frameWidth - 736.dp) * (9f / 32f)).toPx()
							scaleX = scale
							scaleY = scale
						}
						.then(if (blur) Modifier.blur(10.dp) else Modifier),
				)
			}
		}
		if (featured && wide && allowPreview && !blur && item != null) key(item.id) {
			CinemaTrailer(item, Modifier.fillMaxSize())
		}
		if (featured) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
			0f to Color(0x42000000), .3f to Color.Transparent,
		)).background(Brush.horizontalGradient(
			0f to lerp(CinemaNight, ambient, .25f).copy(alpha = .96f), .18f to lerp(CinemaNight, ambient, .5f).copy(alpha = .9f), .285f to ambient.copy(alpha = .84f),
			.34f to ambient.copy(alpha = .81f), .43f to ambient.copy(alpha = .62f),
			.53f to ambient.copy(alpha = .23f), .65f to ambient.copy(alpha = 0f),
		)).background(Brush.verticalGradient(
			.43f to clear, .61f to lerp(CinemaNight, ambient, .27f).copy(alpha = .63f), .79f to lerp(CinemaNight, ambient, .18f).copy(alpha = .93f), 1f to CinemaNight,
		)))
		else Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
			0f to CinemaNight,
			left / 960f to ambient,
			(if (wide) 0.46f else if (sub) 0.64f else 0.47f) to CinemaNight.copy(alpha = if (wide) 0.45f else 0.69f),
			(if (sub) 0.87f else if (wide) 0.60f else 0.66f) to clear,
		)).background(Brush.verticalGradient(
			0f to CinemaNight.copy(alpha = 0.12f), 0.23f to clear, 0.40f to clear,
			(if (wide) 0.56f else 0.53f) to CinemaNight.copy(alpha = if (wide) 0.27f else 0.66f),
			(if (wide) 0.74f else 0.68f) to CinemaNight,
		)))
	}
}

private const val LIBRARY_WIDTH = 762
private const val LIBRARY_LEFT = 213

@Composable
internal fun drawerFrame(target: RailTarget, genre: String?, libraries: List<BaseItemDto>): RailFrame {
	val api = koinInject<ApiClient>()
	val profile = SilkfinPrefs.store(LocalContext.current)
	val library = target.library
	val favorites = target.page == CinemaPage.Favorites
	val type = when (library?.collectionType) {
		CollectionType.MOVIES -> setOf(BaseItemKind.MOVIE)
		CollectionType.TVSHOWS -> setOf(BaseItemKind.SERIES)
		CollectionType.MUSIC -> setOf(BaseItemKind.AUDIO)
		else -> setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
	}
	val frame by produceState(RailFrame(target, genre, null, libraries), api, profile, target, genre, libraries) {
		if (target.page == CinemaPage.Home) {
			val featured = api.featuredMovies(profile)
			if (featured.isNotEmpty()) { value = RailFrame(target, genre, featured, libraries); return@produceState }
		}
		value = try {
			withContext(Dispatchers.IO) {
				if (library != null && library.collectionType in setOf(CollectionType.MOVIES, CollectionType.TVSHOWS)) {
					val page = api.loadLibraryPreview(library)
					return@withContext RailFrame(target, genre, page.titles, libraries, page)
				}
				val music = library?.collectionType == CollectionType.MUSIC
				suspend fun load(sort: ItemSortBy, played: Boolean? = null) = api.itemsApi.getItems(
					parentId = library?.id, includeItemTypes = type,
					genres = genre?.let { setOf(it) }, recursive = true, limit = 40, isPlayed = played,
					isFavorite = true.takeIf { favorites },
					sortBy = setOf(sort), sortOrder = setOf(SortOrder.DESCENDING),
					imageTypeLimit = 1, fields = ItemRepository.browseFields + ItemFields.PROVIDER_IDS, enableTotalRecordCount = false,
				).content.items
				val recent = if (music) load(ItemSortBy.DATE_PLAYED, true).ifEmpty { load(ItemSortBy.DATE_CREATED) }
					else load(ItemSortBy.DATE_CREATED)
				RailFrame(target, genre, cinemaGroups(recent).take(7).map { it.first() }, libraries)
			}
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (failure: Exception) {
			Timber.w("Preview unavailable (%s)", failure.javaClass.simpleName)
			RailFrame(target, genre, emptyList(), libraries)
		}
	}
	return frame
}

// Decode the same URL at the same size as BackgroundService and hold the crop
// still while the sidebar closes. Only the title and shelf move.
@Composable
internal fun DrawerBackdrop(frame: RailFrame) {
	val head = frame.titles?.firstOrNull() ?: return
	val api = koinInject<ApiClient>()
	val width = LocalContext.current.resources.displayMetrics.widthPixels.coerceIn(1280, 1920)
	val art = head.itemBackdropImages.firstOrNull()?.getUrl(api, maxWidth = width)
	Image(
		rememberAsyncImagePainter(art, koinInject<ImageLoader>()), null, contentScale = ContentScale.Crop,
		modifier = Modifier.offset(x = LIBRARY_LEFT.dp, y = (-12).dp).size(LIBRARY_WIDTH.dp, (LIBRARY_WIDTH * 9f / 16).dp),
	)
	val clear = CinemaNight.copy(alpha = 0f)
	Box(Modifier.fillMaxSize()
		.background(Brush.horizontalGradient(0f to CinemaNight, LIBRARY_LEFT / 960f to CinemaNight,
			.46f to CinemaNight.copy(alpha = .45f), .60f to clear))
		.background(Brush.verticalGradient(0f to CinemaNight.copy(alpha = .12f), .23f to clear,
			.40f to clear, .56f to CinemaNight.copy(alpha = .27f), .74f to CinemaNight)))
}

@Composable
internal fun DrawerPreview(frame: RailFrame, offset: androidx.compose.ui.unit.Dp) {
	val api = koinInject<ApiClient>()
	val loader = koinInject<ImageLoader>()
	val items = frame.titles
	val target = frame.target
	val library = target.library
	val home = target.page == CinemaPage.Home
	val label = frame.genre ?: library?.libraryTitle(frame.libraries) ?: if (home) "Home" else "Favorites"
	val head = items?.firstOrNull()
	val content = Modifier
	Text(label, content.padding(start = offset, top = 25.dp, end = 58.dp), color = CinemaText,
		fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
	if (items == null || head == null) {
		Text(if (items == null) "Loading…" else "No titles to preview",
			content.padding(start = offset, top = 102.dp), color = CinemaText, fontSize = 16.sp)
		return
	}
	val heading = if (home) "Featured" else if (library != null) "New in $label" else "Recently added"
	Box(content.padding(start = offset, top = 58.dp, end = 32.dp)) {
		CinemaPreview(null, head, feature = home)
	}
	if (library != null) ShelfAction(library.shelfActionLabel(), content.padding(start = offset, top = 239.dp))
	val factor = shelfScale(LocalContext.current.spacing())
	Column(content.padding(start = offset, top = 289.dp)) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			Text(
				heading, color = CinemaText, fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp,
				lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
			Icon(ImageVector.vectorResource(R.drawable.wave_right), null, Modifier.size(14.dp), Color(0xFFC8C8CA))
		}
		Spacer(Modifier.height(11.5.dp))
		// The row is a preview, with no second focus target while the drawer owns the remote.
		Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			for (item in items.take(if (factor < 1f) 8 else 7)) key(item.id) {
				Box(
					Modifier.size(126.dp * factor, (if (library?.collectionType == CollectionType.MUSIC) 126.dp else 189.dp) * factor).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1D1D21)),
					contentAlignment = Alignment.Center,
				) {
					Text(
						item.name.orEmpty(), Modifier.padding(10.dp), color = CinemaText,
						fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
					)
					val poster = item.cinemaCardImage(false)
					Image(
						rememberAsyncImagePainter(poster?.getUrl(api, maxWidth = 510), loader, onSuccess = { success ->
							if (poster?.type == org.jellyfin.sdk.model.api.ImageType.PRIMARY) {
								val bitmap = (success.result.image as? coil3.BitmapImage)?.bitmap
								if (bitmap != null) frame.libraryPreview?.posters?.put(item, bitmap)
							}
						}),
						contentDescription = null,
						modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
					)
					if (item.type == BaseItemKind.SERIES && item.productionYear != null) Text(
						item.productionYear.toString(), Modifier.align(Alignment.TopStart).padding(7.dp)
							.background(Color(0xE0141519), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
						fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = CinemaText,
					)
				}
			}
		}
	}
}
