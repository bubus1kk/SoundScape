package com.soundscape.app.device

import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import android.os.VibrationEffect
import android.media.AudioAttributes
import android.provider.Settings
import android.view.View
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal enum class HapticResult { Requested, LegacyPulseRequested, NoView, SystemDisabled, NoMotor, Declined, Failed }

internal fun interface HapticOutput {
    fun perform(effect: HapticEffect): HapticResult
}

internal class PreferenceHaptics(
    private val enabled: suspend () -> Boolean,
    private val foregroundOutput: () -> HapticOutput?,
    private val diagnostic: (String) -> Unit = {},
) : HapticFeedbackController {
    override suspend fun play(effect: HapticEffect) {
        val output = foregroundOutput()
        val result = when {
            output == null -> HapticResult.NoView
            !isEnabled() -> return diagnostic("$effect appDisabled")
            output !== foregroundOutput() -> HapticResult.NoView
            else -> try {
                output.perform(effect)
            } catch (_: RuntimeException) {
                HapticResult.Failed
            }
        }
        diagnostic("$effect $result")
    }

    private suspend fun isEnabled() = try {
        enabled()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        false
    }
}

/** Holds the resumed window weakly and reads the committed DataStore preference at dispatch. */
@Singleton
internal class AndroidHaptics @Inject constructor(settings: DiscoverySettings) : HapticFeedbackController {
    private var output: ViewHapticOutput? = null
    private val controller = PreferenceHaptics(
        enabled = { settings.preferences.first().hapticsEnabled },
        foregroundOutput = { output },
        diagnostic = ::hapticsDebug,
    )

    fun attach(view: View) {
        output = ViewHapticOutput(view)
    }

    fun detach(view: View) {
        if (output?.view?.get() === view) output = null
    }

    override suspend fun play(effect: HapticEffect) = controller.play(effect)
}

private class ViewHapticOutput(view: View) : HapticOutput {
    val view = WeakReference(view)

    override fun perform(effect: HapticEffect): HapticResult {
        val target = view.get()?.takeIf { it.isAttachedToWindow && it.isShown } ?: return HapticResult.NoView
        return dispatchHaptic(
            effect, Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
            systemEnabled = { target.isHapticFeedbackEnabled && target.legacyHapticsEnabled() },
            hasMotor = target::hasHapticMotor,
            native = { ViewCompat.performHapticFeedback(target, it.nativeConstant()) },
            legacy = target::playLegacyPulse,
        )
    }
}

internal fun dispatchHaptic(
    effect: HapticEffect, legacyAndroid: Boolean, systemEnabled: () -> Boolean, hasMotor: () -> Boolean,
    native: (HapticEffect) -> Boolean, legacy: (Long) -> Boolean,
): HapticResult {
    val duration = if (legacyAndroid) legacyDuration(effect) else null
    return when {
        !systemEnabled() -> HapticResult.SystemDisabled
        !hasMotor() -> HapticResult.NoMotor
        duration != null -> if (legacy(duration)) HapticResult.LegacyPulseRequested else HapticResult.Declined
        native(effect) -> HapticResult.Requested
        else -> HapticResult.Declined
    }
}

private const val MEDIUM_PULSE_MS = 35L
private const val SUCCESS_PULSE_MS = 55L

private fun legacyDuration(effect: HapticEffect): Long? = when (effect) {
    HapticEffect.Medium -> MEDIUM_PULSE_MS
    HapticEffect.Success -> SUCCESS_PULSE_MS
    HapticEffect.Light, HapticEffect.Selection -> null
}

@Suppress("DEPRECATION")
private fun View.playLegacyPulse(duration: Long): Boolean {
    val vibrator = context.getSystemService(Vibrator::class.java) ?: return false
    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE), attributes)
    return true
}

@Suppress("DEPRECATION")
private fun View.legacyHapticsEnabled(): Boolean {
    // Modern Android applies its touch feedback policy inside the native call.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true
    return Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
}

@Suppress("DEPRECATION")
private fun View.hasHapticMotor(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.hasVibrator() == true
} else {
    context.getSystemService(Vibrator::class.java)?.hasVibrator() == true
}

private fun HapticEffect.nativeConstant(): Int = when (this) {
    HapticEffect.Light -> HapticFeedbackConstantsCompat.KEYBOARD_TAP
    HapticEffect.Selection -> HapticFeedbackConstantsCompat.CLOCK_TICK
    HapticEffect.Medium -> HapticFeedbackConstantsCompat.LONG_PRESS
    HapticEffect.Success -> HapticFeedbackConstantsCompat.CONFIRM
}
