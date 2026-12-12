package com.soundscape.app.device

import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidHapticsTest {
    @Test fun legacyMediumAndSuccessUseOnePulseAndKeepNativeLightAndSelection() {
        val effects = mutableListOf<HapticEffect>()
        val pulses = mutableListOf<Long>()
        fun play(effect: HapticEffect, legacyAndroid: Boolean) = dispatchHaptic(
            effect, legacyAndroid, { true }, { true }, effects::add, pulses::add,
        )
        assertEquals(HapticResult.LegacyPulseRequested, play(HapticEffect.Medium, true))
        assertEquals(HapticResult.LegacyPulseRequested, play(HapticEffect.Success, true))
        assertEquals(HapticResult.Requested, play(HapticEffect.Light, true))
        assertEquals(HapticResult.Requested, play(HapticEffect.Selection, true))
        assertEquals(HapticResult.Requested, play(HapticEffect.Success, false))
        assertEquals(listOf(35L, 55L), pulses)
        assertEquals(listOf(HapticEffect.Light, HapticEffect.Selection, HapticEffect.Success), effects)
    }

    @Test fun legacyPulseCannotBypassSystemSettingsOrMissingHardware() {
        assertEquals(HapticResult.SystemDisabled, dispatchHaptic(
            HapticEffect.Medium, true, { false }, { error("Unexpected hardware check") },
            { error("Native request") }, { error("Vibrator request") },
        ))
        assertEquals(HapticResult.NoMotor, dispatchHaptic(
            HapticEffect.Success, true, { true }, { false },
            { error("Native request") }, { error("Vibrator request") },
        ))
    }

    @Test fun currentPreferenceControlsAllEffectsWithoutRestart() = runTest {
        var enabled = false
        val effects = mutableListOf<HapticEffect>()
        val output = HapticOutput { effects += it; HapticResult.Requested }
        val controller = PreferenceHaptics({ enabled }, { output })
        HapticEffect.entries.forEach { controller.play(it) }
        assertEquals(emptyList<HapticEffect>(), effects)
        enabled = true
        HapticEffect.entries.forEach { controller.play(it) }
        enabled = false
        controller.play(HapticEffect.Light)
        assertEquals(HapticEffect.entries.toList(), effects)
    }

    @Test fun nativeDeclinesAndHardwareFailuresNeverTriggerASecondRequest() = runTest {
        val reports = mutableListOf<String>()
        val outcomes = listOf(HapticResult.NoMotor, HapticResult.SystemDisabled, HapticResult.Declined)
        var calls = 0
        val output = HapticOutput { outcomes.getOrNull(calls++) ?: throw SecurityException() }
        val controller = PreferenceHaptics({ true }, { output }, reports::add)
        repeat(outcomes.size + 1) { controller.play(HapticEffect.Success) }
        assertEquals(4, calls)
        assertEquals((outcomes + HapticResult.Failed).map { "Success $it" }, reports)
    }

    @Test fun windowReplacementWhileReadingPreferencesDropsThePendingEffect() = runTest {
        val effects = mutableListOf<HapticEffect>()
        var output: HapticOutput? = HapticOutput { effects += it; HapticResult.Requested }
        val controller = PreferenceHaptics(enabled = { output = null; true }, foregroundOutput = { output })
        controller.play(HapticEffect.Light)
        controller.play(HapticEffect.Light)
        assertEquals(emptyList<HapticEffect>(), effects)
    }

    @Test fun enablingConfirmsOnlyACommittedTransition() = runTest {
        val settings = Settings()
        val effects = mutableListOf<HapticEffect>()
        val haptics = HapticFeedbackController { effects += it }
        saveHaptics(settings, haptics, true)
        saveHaptics(settings, haptics, false)
        settings.fail = true
        assertEquals(DomainResult.Failure(DomainError.Unexpected), saveHaptics(settings, haptics, true))
        assertEquals(emptyList<HapticEffect>(), effects)
        settings.fail = false
        repeat(2) { saveHaptics(settings, haptics, true) }
        assertEquals(listOf(HapticEffect.Light), effects)
    }

    private class Settings : DiscoverySettings {
        override val preferences = MutableStateFlow(DiscoveryPreferences())
        var fail = false
        override suspend fun update(preferences: DiscoveryPreferences): DomainResult<Unit> {
            this.preferences.value = preferences
            return DomainResult.Success(Unit)
        }

        override suspend fun setHapticsEnabled(enabled: Boolean): DomainResult<Boolean> {
            if (fail) return DomainResult.Failure(DomainError.Unexpected)
            val changed = preferences.value.hapticsEnabled != enabled
            preferences.value = preferences.value.copy(hapticsEnabled = enabled)
            return DomainResult.Success(changed)
        }
    }
}
