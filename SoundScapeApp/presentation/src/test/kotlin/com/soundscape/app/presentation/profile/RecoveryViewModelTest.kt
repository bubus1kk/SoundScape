package com.soundscape.app.presentation.profile

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.usecase.PasswordRecovery
import com.soundscape.app.core.domain.usecase.RecoveryAttempt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var model: RecoveryViewModel
    private lateinit var attempts: MutableList<Attempt>
    private val form get() = model.state.value

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        attempts = mutableListOf()
        model = RecoveryViewModel(PasswordRecovery { Attempt(it).also(attempts::add) },
            { dispatcher.scheduler.currentTime })
    }

    @After fun tearDown() {
        model.cancel()
        Dispatchers.resetMain()
    }

    @Test fun validatesAndCompletesWithLeadingZeroAndEightCharacterPassword() = runTest(dispatcher) {
        model.edit(RecoveryEdit.Email, "bad-address")
        model.send()
        assertEquals("invalid_email", form.fieldError?.reason)
        assertTrue(attempts.isEmpty())
        model.edit(RecoveryEdit.Email, "  user@example.test  ")
        model.send()
        model.send()
        assertEquals(RecoveryOperation.Send, form.operation)
        runCurrent()
        val attempt = attempts.single()
        assertEquals("user@example.test", attempt.email)
        assertEquals(1, attempt.sent)
        assertEquals(RecoveryStage.Code, form.stage)
        model.edit(RecoveryEdit.Code, "١01-2 3459")
        assertEquals("012345", form.code)
        assertTrue(attempt.checked.isEmpty())
        model.verify()
        model.send()
        runCurrent()
        assertEquals(listOf("012345"), attempt.checked)
        assertEquals("", form.code)
        assertEquals(RecoveryStage.Password, form.stage)
        model.edit(RecoveryEdit.Password, "1234567")
        model.save()
        runCurrent()
        assertEquals("too_short", form.fieldError?.reason)
        model.edit(RecoveryEdit.Password, " 1234567")
        model.edit(RecoveryEdit.Repeated, "other")
        model.save()
        runCurrent()
        assertEquals("mismatch", form.fieldError?.reason)
        model.edit(RecoveryEdit.Repeated, " 1234567")
        assertFalse(form.toString().contains("1234567"))
        model.save()
        model.save()
        runCurrent()
        assertEquals(listOf(" 1234567"), attempt.changed)
        assertTrue(attempt.invalidated.value)
        assertEquals(RecoveryState(stage = RecoveryStage.Success), form)
    }

    @Test fun resendUsesMonotonicCooldownAndRetryAfterWithoutAutomaticRequests() = runTest(dispatcher) {
        model.prefill("user@example.test")
        model.send()
        runCurrent()
        val attempt = attempts.single()
        model.edit(RecoveryEdit.Code, "012345")
        model.send()
        runCurrent()
        assertEquals(1, attempt.sent)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0L, form.seconds)
        assertEquals(1, attempt.sent)
        attempt.sendResult = DomainResult.Failure(DomainError.RateLimited(75.seconds))
        model.send()
        runCurrent()
        assertEquals(75L, form.seconds)
        assertEquals("012345", form.code)
        advanceTimeBy(75_000)
        runCurrent()
        attempt.sendResult = DomainResult.Success(Unit)
        model.send()
        runCurrent()
        assertEquals(3, attempt.sent)
        assertEquals("", form.code)
        assertEquals(60L, form.seconds)
    }

    @Test fun lateVerificationCannotAdvanceAnEditedAddressAndExpiryClearsPasswords() = runTest(dispatcher) {
        model.edit(RecoveryEdit.Email, "first@example.test")
        model.send()
        runCurrent()
        val first = attempts.single()
        first.verification = CompletableDeferred()
        model.edit(RecoveryEdit.Code, "012345")
        model.verify()
        runCurrent()
        model.editAddress()
        model.edit(RecoveryEdit.Email, "second@example.test")
        first.verification?.complete(DomainResult.Success(Unit))
        runCurrent()
        assertEquals(RecoveryStage.Email, form.stage)
        assertEquals("second@example.test", form.email)
        assertTrue(first.invalidated.value)
        advanceTimeBy(60_000)
        runCurrent()
        model.send()
        runCurrent()
        model.edit(RecoveryEdit.Code, "012345")
        model.verify()
        runCurrent()
        model.edit(RecoveryEdit.Password, "password")
        attempts.last().close()
        runCurrent()
        assertEquals(RecoveryStage.Email, form.stage)
        assertEquals(RecoveryNotice.Expired, form.notice)
        assertEquals("", form.password)
    }

    @Test fun ambiguousPasswordUpdateClearsFieldsAndOffersRestart() = runTest(dispatcher) {
        model.edit(RecoveryEdit.Email, "user@example.test")
        model.send()
        runCurrent()
        model.edit(RecoveryEdit.Code, "012345")
        model.verify()
        runCurrent()
        attempts.single().changeResult = DomainResult.Failure(DomainError.Timeout)
        model.edit(RecoveryEdit.Password, "password")
        model.edit(RecoveryEdit.Repeated, "password")
        model.save()
        runCurrent()
        assertEquals(RecoveryStage.Uncertain, form.stage)
        assertEquals("", form.password)
        assertEquals("", form.repeated)
        model.editAddress()
        assertEquals("user@example.test", form.email)
        assertEquals(RecoveryStage.Email, form.stage)
    }

    private class Attempt(val email: String) : RecoveryAttempt {
        override val invalidated = MutableStateFlow(false)
        var sent = 0
        val checked = mutableListOf<String>()
        val changed = mutableListOf<String>()
        var verification: CompletableDeferred<DomainResult<Unit>>? = null
        var sendResult: DomainResult<Unit> = DomainResult.Success(Unit)
        var changeResult: DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun sendCode(): DomainResult<Unit> {
            sent++
            return sendResult
        }

        override suspend fun verify(code: String): DomainResult<Unit> = withContext(NonCancellable) {
            checked += code
            verification?.await() ?: DomainResult.Success(Unit)
        }

        override suspend fun changePassword(password: String): DomainResult<Unit> {
            changed += password
            return changeResult
        }

        override fun close() { invalidated.value = true }
    }
}
