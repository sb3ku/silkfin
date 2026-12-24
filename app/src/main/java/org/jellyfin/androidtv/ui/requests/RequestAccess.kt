package org.jellyfin.androidtv.ui.requests

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.UserDto

internal data class RequestAccess(val client: RequestsClient? = null, val checking: Boolean = false)

internal val LocalRequestAccess = compositionLocalOf { RequestAccess() }

@Composable
internal fun rememberRequestAccess(api: ApiClient, sessions: SessionRepository, user: UserDto?): RequestAccess {
	if (org.jellyfin.androidtv.ui.settings.SilkfinPrefs.kids(androidx.compose.ui.platform.LocalContext.current)) return RequestAccess()
	val current by sessions.currentSession.collectAsState()
	val state by sessions.state.collectAsState()
	val session = current ?: return RequestAccess()
	if (state != SessionRepositoryState.READY || user == null || user.id != session.userId || user.policy?.isAdministrator != true) {
		return RequestAccess()
	}
	return key(session.serverId, session.userId) {
		val access by produceState(RequestAccess(checking = true), api) {
			val client = RequestsClient(api, sessions, session)
			value = try {
				RequestAccess(client.takeIf { it.available() })
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				// Servers without the optional plugin should keep the standard navigation.
				RequestAccess()
			}
		}
		access
	}
}
