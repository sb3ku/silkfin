package org.jellyfin.androidtv.ui.home

import android.content.Context
import org.jellyfin.androidtv.ui.base.silkPanel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.leanback.widget.Row
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.shared.toolbar.navigationColors
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.koin.compose.koinInject

// Different cuts keep their own IDs, playback state and deletion checks. Never match by title alone.
internal fun cinemaGroups(items: List<BaseItemDto>) = items.distinctBy { it.id }.groupBy { item ->
	val id = item.providerIds?.get("Tmdb")?.toLongOrNull()?.takeIf { it > 0 }
	if (item.type == BaseItemKind.MOVIE && id != null && item.productionYear != null)
		"movie/$id/${item.productionYear}" else item.id.toString()
}.values

internal class CinemaVersions(val choices: List<BaseItemDto>) : BaseItemDtoBaseRowItem(choices.first())

internal class CinemaLibraryAdapter @JvmOverloads constructor(
	context: Context, query: GetItemsRequest, chunk: Int, presenter: CardPresenter, parent: MutableObjectAdapter<Row>?,
	parentThumb: Boolean = false, fixedHeight: Boolean = false, private var preview: LibraryPreview? = null,
) : ItemRowAdapter(context, query.copy(fields = query.fields.orEmpty().toSet() + ItemFields.PROVIDER_IDS), chunk,
	parentThumb, fixedHeight, presenter, parent, QueryType.Items) {
	init {
		preview?.let { presenterSelector = PreviewPosterSelector(it.posters, presenter) }
	}

	// Server offsets count files, the carousel counts titles.
	// A server can return an ID query in library order. Preserve the editorial order of each shelf.
	private val rank = query.ids.orEmpty().withIndex().associate { it.value to it.index }
	private val entries = mutableListOf<BaseItemDto>()
	val offset get() = entries.size

	fun takePreview(query: GetItemsRequest) = preview?.take(query, SilkfinPrefs.current()).also { preview = null }

	fun applyPage(first: Boolean, page: List<BaseItemDto>, total: Int) {
		if (first) {
			if (entries.isNotEmpty()) (presenterSelector as? PreviewPosterSelector)?.posters?.clear()
			entries.clear()
		}
		entries.addAll(page)
		val groups = cinemaGroups(if (rank.isEmpty()) entries else entries.sortedBy { rank[it.id] ?: Int.MAX_VALUE })
		totalItems = groups.size + if (page.isEmpty()) 0 else (total - entries.size).coerceAtLeast(0)
		replaceAll(groups.map { if (it.size > 1) CinemaVersions(it) else BaseItemDtoBaseRowItem(it.first(), preferParentThumb, isStaticHeight) },
			areContentsTheSame = { a, b -> a === b })
		itemsLoaded = groups.size
	}
}

@Composable
internal fun CinemaVersionPicker(items: List<BaseItemDto>, dismiss: () -> Unit, choose: (UUID) -> Unit) {
	val api = koinInject<ApiClient>()
	val first = remember { FocusRequester() }
	val details by produceState<Map<UUID, BaseItemDto>>(emptyMap(), items) {
		try {
			value = api.itemsApi.getItems(ids = items.map { it.id }, fields = setOf(ItemFields.MEDIA_SOURCES))
				.content.items.associateBy { it.id }
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			// Both detail pages remain reachable while technical data is unavailable.
		}
	}
	Dialog(onDismissRequest = dismiss) {
		Column(Modifier.width(398.dp).silkPanel()
			.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
			Text(items.first().name.orEmpty(), color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
			Text("Choose a version to view details", Modifier.padding(bottom = 7.dp), color = Color(0xFFBCBCC3))
			items.forEachIndexed { index, item ->
				val source = details[item.id]?.mediaSources?.firstOrNull()
				val streams = source?.mediaStreams.orEmpty()
				val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
				val audio = streams.firstOrNull { it.type == MediaStreamType.AUDIO }
				val facts = listOfNotNull(video?.width?.let { "${it} × ${video.height ?: "?"}" }, video?.codec?.uppercase(Locale.ROOT),
					audio?.codec?.uppercase(Locale.ROOT), source?.size?.let {
					String.format(Locale.ENGLISH, "%.1f GB", it / 1e9)
				}).joinToString("  ·  ")
				ButtonBase(
					onClick = { choose(item.id) }, colors = navigationColors(Color(0x14FFFFFF)),
					modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(first) else Modifier),
					shape = RoundedCornerShape(12.dp),
				) {
					Text("Version ${index + 1}" + if (facts.isBlank()) "" else "    $facts", Modifier.padding(14.dp))
				}
			}
			LaunchedEffect(Unit) { first.requestFocus() }
		}
	}
}
