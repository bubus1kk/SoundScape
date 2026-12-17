package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.*
import com.soundscape.app.core.domain.repository.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AccountTest {
    @Test fun `account lifecycle keeps guest email recovery and deletion outcomes distinct`() = runTest {
        val auth = FakeAuth()
        val calls = mutableListOf<String>()
        val repository = object : AccountRepository, AuthRepository by auth {
            override val session = MutableStateFlow<AccountSession>(AccountSession.Guest)
            override suspend fun register(email: String, password: String): DomainResult<RegistrationStatus> {
                if (email == "unavailable@example.test") return DomainResult.Failure(DomainError.Network)
                calls.add(email)
                return DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED)
            }
            override suspend fun verifyEmail(purpose: EmailVerificationPurpose, proof: EmailVerificationProof): DomainResult<AccountSession> {
                calls.add(purpose.name)
                return DomainResult.Success(AccountSession.Active(id))
            }
            override suspend fun resendSignup(email: String) = DomainResult.Success(Unit)
            override suspend fun recover(email: String): DomainResult<Unit> {
                calls.add(email)
                return DomainResult.Success(Unit)
            }
            override suspend fun changePassword(password: String): DomainResult<Unit> {
                calls.add("changePassword")
                return DomainResult.Success(Unit)
            }
            override suspend fun refresh() = DomainResult.Failure(DomainError.SessionUnavailable(SessionFailure.REVOKED))
            override suspend fun logout() = DomainResult.Success(Unit)
            override suspend fun deleteAccount(): DomainResult<AccountDeletionStatus> {
                calls.add("delete")
                return DomainResult.Success(AccountDeletionStatus.PENDING)
            }
        }
        val account = ManageAccountUseCase(repository)
        listOf("", "bad", "a..b@test.net", "a@-test.net", "a@b..net").forEach {
            assertValidation(account.register(it, "abcdefgh"))
        }
        assertValidation(account.register("owner@example.test", "1234567"))
        assertValidation(account.register("owner@example.test", ""))
        assertValidation(account.recover("bad"))
        assertValidation(account.verify(EmailVerificationPurpose.SIGN_UP, EmailVerificationProof.LinkHash(" ")))
        assertValidation(account.changePassword(""))
        assertValidation(account.delete(false))
        assertTrue(calls.isEmpty())
        val purpose = EmailVerificationPurpose.SIGN_UP
        val email = "owner@example.test"
        for (code in listOf("", "01234", "1234567", "١٢٣٤٥٦", "12345x")) {
            assertValidation(account.verify(purpose, EmailVerificationProof.Code(email, code)))
        }
        assertValidation(account.resendSignup("bad"))
        assertSuccess(account.resendSignup(email))
        assertSuccess(account.verify(purpose, EmailVerificationProof.Code(email, "012345")))
        assertEquals(listOf("SIGN_UP"), calls)
        calls.clear()
        assertEquals(DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED),
            account.register(" owner@example.test ", "abcdefgh"))
        assertEquals(DomainResult.Failure(DomainError.Network),
            account.register("unavailable@example.test", "longer than eight"))
        assertSuccess(account.recover("owner@example.test"))
        assertEquals(DomainResult.Success(AccountSession.Active(id)), account.verify(EmailVerificationPurpose.RECOVERY, EmailVerificationProof.Code("owner@example.test", "otp")))
        assertSuccess(account.changePassword("new secret"))
        assertEquals(DomainResult.Success(AccountDeletionStatus.PENDING), account.delete(true))
        assertEquals(listOf("owner@example.test", "owner@example.test", "RECOVERY", "changePassword", "delete"), calls)
    }

    @Test fun `profile editing validates name and preserves avatar selection`() = runTest {
        val edits = mutableListOf<ProfileEdit>()
        val useCase = EditProfileUseCase(object : ProfileEditor {
            override suspend fun update(edit: ProfileEdit): DomainResult<UserProfile> {
                edits.add(edit)
                return DomainResult.Success(profile)
            }
            override suspend fun uploadAvatar(image: MediaReference) = DomainResult.Success(image.value)
        })
        assertValidation(useCase(ProfileEdit("  ")))
        assertValidation(useCase(ProfileEdit("a".repeat(41))))
        assertTrue(edits.isEmpty())
        assertEquals(DomainResult.Success(profile), useCase(ProfileEdit("  Name  ", AvatarChange.Replace("avatar.png"))))
        assertEquals(listOf(ProfileEdit("Name", AvatarChange.Replace("avatar.png"))), edits)
    }
}
