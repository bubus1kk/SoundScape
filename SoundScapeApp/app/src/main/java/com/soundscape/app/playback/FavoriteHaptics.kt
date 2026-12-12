package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController

/** Called once by the initiating mutation after a confirmed transition. */
internal suspend fun HapticFeedbackController.confirmTrackFavorite(
    target: SocialTarget, previous: Boolean?, desired: Boolean?, result: SocialState,
) {
    val added = previous == false && desired == true
    if (target.kind == SocialKind.FAVORITE && added && result.active) {
        play(HapticEffect.Light)
    }
}
