package com.soundscape.app.playback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal data class HomeFavoriteKey(val account: UUID, val identity: UUID, val track: UUID)

internal data class HomeFavorite(
    val key: HomeFavoriteKey? = null,
    val active: Boolean? = null,
    val loading: Boolean = false,
)

/** Binds the heart to the server's FAVORITE state for this track and sign-in. */
@HiltViewModel
internal class HomeFavoriteViewModel @Inject constructor(
    private val profile: ProfileSession,
    private val social: SocialRepository,
    private val haptics: HapticFeedbackController = HapticFeedbackController.None,
) : ViewModel() {
    val account = profile.accountId
    val identity = profile.signInIdentity
    val state = MutableStateFlow(HomeFavorite())
    val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var request: Job? = null

    fun select(key: HomeFavoriteKey?) {
        if (state.value.key == key) return
        request?.cancel()
        state.value = HomeFavorite(key)
        if (key != null) perform(key, null, null, notify = false)
    }

    fun toggle(key: HomeFavoriteKey) {
        val current = state.value
        if (current.key != key || current.loading) return
        perform(key, current.active?.not(), current.active, notify = true)
    }

    private fun perform(key: HomeFavoriteKey, desired: Boolean?, previous: Boolean?, notify: Boolean) {
        if (!matches(key)) return
        state.value = HomeFavorite(key, previous, loading = true)
        request = viewModelScope.launch {
            if (!matches(key)) return@launch
            val target = SocialTarget(SocialKind.FAVORITE, key.track)
            val result: DomainResult<SocialState> = if (desired == null) social.read(target)
            else social.set(target, desired)
            ensureActive()
            if (!matches(key)) return@launch
            state.value = when (result) {
                is DomainResult.Success -> HomeFavorite(key, result.value.active)
                is DomainResult.Failure -> {
                    if (notify) failures.tryEmit(Unit)
                    HomeFavorite(key, previous)
                }
            }
            if (result is DomainResult.Success) haptics.confirmTrackFavorite(target, previous, desired, result.value)
        }
    }

    private fun matches(key: HomeFavoriteKey): Boolean =
        key == state.value.key && key.account == account.value && key.identity == identity.value
}
