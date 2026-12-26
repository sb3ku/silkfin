package org.jellyfin.androidtv.ui.itemdetail

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Presenter
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind
import org.koin.compose.koinInject

// Jellyfin can return directors first. Retain the server's billing order within each group.
fun castFirst(people: List<BaseItemPerson>) = people.sortedBy { it.type != PersonKind.ACTOR }

internal fun BaseItemPerson.fullCredit(): String {
	val job = role?.trim()?.takeIf(String::isNotEmpty)
		?: type?.name?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
	return listOfNotNull(name?.trim()?.takeIf(String::isNotEmpty), job).joinToString("   ·   ")
}

/** Preserve the standard click and long-press actions of each Leanback item. */
abstract class DetailCardPresenter<T : Any> : Presenter() {
	protected abstract fun bind(item: Any?): T?
	@Composable protected abstract fun Card(item: T, focused: Boolean)

	private class CardHolder(view: ComposeView) : ViewHolder(view) {
		var item by mutableStateOf<Any?>(null)
		var focused by mutableStateOf(false)
	}

	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply { prepareMovieRow(parent) }
		val holder = CardHolder(view)
		view.isFocusable = true
		view.isFocusableInTouchMode = true
		view.setOnLongClickListener {
			it.context.getActivity()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) ?: false
		}
		view.setOnFocusChangeListener { _, hasFocus -> holder.focused = hasFocus }
		view.setContent {
			@Suppress("UNCHECKED_CAST")
			JellyfinTheme { (holder.item as? T)?.let { Card(it, holder.focused) } }
		}
		return holder
	}

	override fun onBindViewHolder(holder: ViewHolder, item: Any?) {
		if (holder is CardHolder) {
			holder.item = bind(item)
			holder.focused = holder.view.isFocused
		}
	}

	override fun onUnbindViewHolder(holder: ViewHolder) {
		if (holder is CardHolder) holder.item = null
	}
}

internal fun portraitInitials(name: String?): String {
	val words = name.orEmpty().trim().split(' ').filter(String::isNotBlank)
	return when {
		words.isEmpty() -> ""
		words.size == 1 -> words.first().take(1)
		else -> words.first().take(1) + words.last().take(1)
	}.uppercase()
}

class MovieCastPresenter(private val movieTab: Boolean = false) : DetailCardPresenter<BaseItemPerson>() {
	override fun bind(item: Any?) = (item as? BaseItemPersonBaseRowItem)?.person

	@Composable
	override fun Card(item: BaseItemPerson, focused: Boolean) {
		if (!movieTab) return Portrait(item, focused)
		MoviePhotoCard(
			item.primaryImage?.getUrl(koinInject<ApiClient>(), maxWidth = 490),
			name = item.name.orEmpty(),
			caption = item.role?.substringBefore(" / ")?.takeIf(String::isNotBlank)
				?: if (item.type == PersonKind.DIRECTOR) "Director" else null,
			focused = focused, portrait = true,
		)
	}
}

@Composable
private fun Portrait(person: BaseItemPerson, focused: Boolean) {
	val painter = rememberAsyncImagePainter(
		model = person.primaryImage?.getUrl(koinInject<ApiClient>(), maxWidth = 250),
		imageLoader = koinInject<ImageLoader>(),
	)
	val state by painter.state.collectAsState()
	Column(Modifier.width(102.dp).height(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Box(
			Modifier.size(69.dp).clip(CircleShape).background(Color(0xff242429))
				.then(if (focused) Modifier.border(2.dp, CinemaIvory, CircleShape) else Modifier),
			contentAlignment = Alignment.Center,
		) {
			if (state is AsyncImagePainter.State.Success) {
				Image(painter, null, Modifier.fillMaxSize(), alignment = BiasAlignment(0f, -.52f), contentScale = ContentScale.Crop)
			} else {
				val initials = portraitInitials(person.name)
				if (initials.isNotBlank()) {
					Text(initials, color = Color(0xffc7c6c5), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
				} else Image(painterResource(R.drawable.cinema_person), null, Modifier.size(30.dp))
			}
		}
		val caption = if (focused && !SilkfinPrefs.reduceMotion(LocalContext.current)) Modifier.basicMarquee() else Modifier
		Text(
			person.name.orEmpty(), caption.padding(top = 7.dp), color = CinemaIvory, fontSize = 11.sp,
			fontWeight = FontWeight.SemiBold, letterSpacing = (-.19).sp, overflow = TextOverflow.Ellipsis, maxLines = 1,
		)
		person.role?.substringBefore(" / ")?.let {
			Text(
				it, caption.padding(top = 4.dp), color = Color(0xFFB1B1B7), fontSize = 10.sp, maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

class MovieExtraPresenter : DetailCardPresenter<BaseItemDto>() {
	override fun bind(item: Any?) = (item as? BaseRowItem)?.baseItem

	@Composable
	override fun Card(item: BaseItemDto, focused: Boolean) {
		MoviePhotoCard(
			item.cinemaCardImage(true)?.getUrl(koinInject<ApiClient>(), maxWidth = 810),
			name = item.name.orEmpty(), caption = item.productionYear?.toString(),
			focused = focused, portrait = false,
		)
	}
}

internal class FeaturePresenter : DetailCardPresenter<DetailFeature>() {
	override fun bind(item: Any?) = item as? DetailFeature

	@Composable
	override fun Card(item: DetailFeature, focused: Boolean) {
		MoviePhotoCard(
			item.artwork.cinemaCardImage(true)?.getUrl(koinInject<ApiClient>(), maxWidth = 810),
			name = item.title, caption = item.caption, focused = focused, portrait = false,
			feature = item,
		)
	}
}

private val photoShade = Brush.verticalGradient(
	.37f to Color.Transparent, .73f to Color(0x96090a0d), 1f to Color(0xed08080a),
)

@Composable
private fun MoviePhotoCard(url: String?, name: String, caption: String?, focused: Boolean, portrait: Boolean, feature: DetailFeature? = null) {
	val painter = rememberAsyncImagePainter(url, koinInject<ImageLoader>())
	val state by painter.state.collectAsState()
	val shape = RoundedCornerShape(8.5.dp)
	Box(
		Modifier.size(if (portrait) 113.dp else 207.dp, 138.5.dp)
			.clip(shape).background(Color(0xff202126))
			.border(if (focused) 2.dp else .75.dp, if (focused) CinemaIvory else Color(0x18ffffff), shape),
		contentAlignment = Alignment.Center,
	) {
		if (state is AsyncImagePainter.State.Success) {
			Image(
				painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
				alignment = if (portrait) BiasAlignment(0f, -.58f) else Alignment.Center,
			)
		} else if (portrait) {
			Text(portraitInitials(name), color = Color(0xffc7c6c5), fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
		}
		Box(Modifier.fillMaxSize().background(photoShade))
		if (feature != null) {
			Box(
				Modifier.align(Alignment.TopStart).padding(9.dp).size(24.dp)
					.background(Color(0xb50d0d11), CircleShape),
				contentAlignment = Alignment.Center,
			) {
				if (feature.number == null) Image(painterResource(R.drawable.wave_play), "Play", Modifier.size(13.dp))
				else Text(feature.number.toString(), color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
			}
		}
		val width = if (portrait) 99.dp else 190.dp
		val scroll = focused && !portrait && !SilkfinPrefs.reduceMotion(LocalContext.current)
		val label = Modifier.width(width).then(if (scroll) Modifier.basicMarquee() else Modifier)
		Column(Modifier.align(Alignment.BottomStart).padding(start = 8.5.dp, bottom = 7.5.dp)) {
			Text(
				name, label, color = Color(0xfff9f8f3), fontSize = if (portrait && name.length >= 16) 10.5.sp else 11.5.sp,
				lineHeight = 15.sp, letterSpacing = (-.24).sp, fontWeight = FontWeight.SemiBold,
				overflow = TextOverflow.Ellipsis, maxLines = 1,
			)
			if (!caption.isNullOrBlank()) Text(
				caption, label.padding(top = 3.dp), color = Color(0xffe3e1e4), fontSize = 10.5.sp, lineHeight = 14.sp,
				letterSpacing = (-.11).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
		}
	}
}
