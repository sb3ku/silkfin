package org.jellyfin.androidtv.ui.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserPolicy
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.util.UUID

internal object SilkfinPrefs : KoinComponent {
	fun profile(server: UUID, user: UUID) = "$server/$user"
	fun current() = get<SessionRepository>().currentSession.value?.let { profile(it.serverId, it.userId) }

	fun store(context: Context): SharedPreferences = context.getSharedPreferences(
		"silkfin_" + (current() ?: "guest").replace('/', '_'), Context.MODE_PRIVATE,
	)

	fun device(context: Context): SharedPreferences = context.getSharedPreferences("silkfin_controls", Context.MODE_PRIVATE)
	fun kids(context: Context) = device(context).contains("child")
	fun allowed(context: Context, server: UUID, user: UUID) =
		device(context).getString("child", null)?.let { it == profile(server, user) } ?: true

	fun eligible(policy: UserPolicy?) = policy != null && !policy.isAdministrator && !policy.enableContentDeletion &&
		policy.enableContentDeletionFromFolders.isNullOrEmpty() &&
		(policy.maxParentalRating != null || !policy.enableAllFolders || !policy.allowedTags.isNullOrEmpty() ||
			!policy.blockedTags.isNullOrEmpty() || !policy.blockedMediaFolders.isNullOrEmpty())

	fun spoilers(context: Context) = store(context).getBoolean("spoilers", false)
	@JvmStatic fun hideEpisode(context: Context, item: BaseItemDto) =
		item.type == BaseItemKind.EPISODE && item.userData?.played != true && spoilers(context)
	@JvmStatic fun displayItem(context: Context, item: BaseItemDto) =
		if (hideEpisode(context, item)) item.copy(
			name = "Episode ${item.indexNumber ?: ""}".trim(),
			overview = "Description hidden until watched",
			imageTags = emptyMap(), backdropImageTags = emptyList(),
			chapters = emptyList(), people = emptyList(),
		) else item
	fun adaptive(context: Context) = store(context).getBoolean("adaptive", true)
	fun reduceMotion(context: Context) = store(context).getBoolean("reduce_motion", false) ||
		if (Build.VERSION.SDK_INT >= 26) !android.animation.ValueAnimator.areAnimatorsEnabled()
		else Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}
