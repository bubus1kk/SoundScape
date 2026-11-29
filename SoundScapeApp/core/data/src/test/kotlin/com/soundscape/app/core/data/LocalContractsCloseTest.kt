package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Client
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.mailToken
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import com.soundscape.app.core.network.GlobalSearchApi
import com.soundscape.app.core.network.GlobalSearchRequestDto
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remaining Auth, social, search and CRUD operations on the isolated migrated API. */
class LocalContractsCloseTest {
    @Test fun savedReferenceAndFavoriteBehaveIndependentlyOfCopy() = runBlocking {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val other = fixture.client("other")
        val ownerId = owner.accountId()
        val page = PageRequest()
        val input = PlaylistInput("Close saved source", Visibility.PUBLIC, closeTracks.take(1))
        val source = owner.playlists.save(create(ownerId), input).success()
        assertTrue(fixture.guest.playlists.list(ContentScope.PUBLIC, page).success().items.any { it.id == source.id })
        val link = SocialTarget(SocialKind.SAVED_PLAYLIST, source.id)
        assertTrue(other.social.set(link, true).success().active)
        assertTrue(other.social.savedPlaylists(page).success().items.any { it.source.id == source.id })
        val copied = other.social.copyPlaylist(source.id, UUID.randomUUID(), UUID.randomUUID()).success().playlist
        assertNotEquals(source.id, copied.id)

        val kind = ShareKind.PLAYLIST
        assertTrue(fixture.guest.social.publicCollection(ownerId, kind, page).success().items
            .any { it.target.id == source.id })
        owner.playlists.delete(MutationIdentity(ownerId, source.id, UUID.randomUUID(), source.revision)).success()
        assertFalse(other.social.savedPlaylists(page).success().items.any { it.source.id == source.id })
        assertEquals(DomainError.NotFound, fixture.guest.playlists.get(source.id).failure())
        assertEquals(copied.id, other.playlists.get(copied.id).success().id)

        val favorite = SocialTarget(SocialKind.FAVORITE, closeTracks.first())
        other.social.set(favorite, true).success()
        assertTrue(other.social.favorites(page).success().items.any { it.id == favorite.id })
        other.social.set(favorite, false).success()
        assertFalse(other.social.favorites(page).success().items.any { it.id == favorite.id })
    }

    @Test fun pinAndJourneyListsAndDeletes() = runBlocking {
        val owner = CloseFixture().client("owner")
        val id = owner.accountId()
        val pinInput = MusicPinInput("Close list pin", GeoPoint.create(52.5, 13.4).success(),
            closeTracks.take(1), Visibility.PUBLIC)
        val pin = owner.pins.save(create(id), pinInput).success()
        val stops = listOf(JourneyStop(closeCity, JourneyStopKind.PLACE), JourneyStop(pin.id, JourneyStopKind.PIN))
        val journey = owner.journeys.save(create(id), JourneyInput("Close list route", Visibility.PRIVATE, stops))
            .success()
        val page = PageRequest()
        assertTrue(owner.pins.listMine(page).success().items.any { it.id == pin.id })
        assertTrue(owner.journeys.list(ContentScope.MINE, page).success().items.any { it.id == journey.id })
        owner.journeys.delete(MutationIdentity(id, journey.id, UUID.randomUUID(), journey.revision)).success()
        owner.pins.delete(MutationIdentity(id, pin.id, UUID.randomUUID(), pin.revision)).success()
        assertEquals(DomainError.NotFound, owner.pins.get(pin.id).failure())
        assertEquals(DomainError.NotFound, owner.journeys.get(journey.id).failure())
    }

    @Test fun fiveSearchCategoriesAndOptInPin() = runBlocking {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val id = owner.accountId()
        val phrase = "Closure Fixture"
        owner.profile().update(ProfileEdit("$phrase listener")).success()
        val playlist = PlaylistInput("$phrase search playlist", Visibility.PUBLIC, closeTracks.take(1))
        owner.playlists.save(create(id), playlist).success()
        val input = MusicPinInput("$phrase search pin", GeoPoint.create(52.5, 13.4).success(),
            closeTracks.take(1), Visibility.PUBLIC)
        val pin = owner.pins.save(create(id), input).success()
        val guest = fixture.guest
        val api = guest.api(GlobalSearchApi::class.java).get()
        val dto = GlobalSearchRequestDto(phrase, null, emptyList(), emptyList(), false, 50, 0)
        val default = guest.remote.execute({ api.search(dto) }) { it.toDomain(dto.limit, 0, false) }.success()
        assertEquals(SearchCategory.entries.toSet(), default.items.map { it.category }.toSet())
        assertFalse(default.items.any { it.id == pin.id })
        val optIn = dto.copy(categories = listOf("PLACE"), includePublicMusicPins = true)
        val places = guest.remote.execute({ api.search(optIn) }) { it.toDomain(optIn.limit, 0, true) }.success()
        assertEquals(SearchPlaceKind.PIN, places.items.single { it.id == pin.id }.placeKind)
        assertTrue(places.items.any { it.placeKind == SearchPlaceKind.PLACE })
        assertTrue(guest.remote.execute({ api.genres() }) { it }.success().any { it.id == CLOSE_GENRE })
        assertTrue(guest.remote.execute({ api.moods() }) { it }.success().any { it.name == "Peaceful" })
    }

    @Test fun localRecoveryChangesPasswordAndDeletesDisposableAccount() = runBlocking {
        val client = CloseFixture().guest
        val email = "network-data-close-recover-${UUID.randomUUID()}@example.com"
        val id = client.registerByEmail(email, "Closure-Original-55")
        client.account.logout().success()
        client.account.recover(email).success()
        val token = mailToken(email, purpose = "recovery")
        val proof = EmailVerificationProof.LinkHash(token)
        assertEquals(id, (client.account.verifyEmail(EmailVerificationPurpose.RECOVERY, proof)
            .success() as AccountSession.Active).userId)
        client.account.changePassword("Closure-Replacement-66").success()
        client.account.logout().success()
        assertEquals(DomainError.InvalidCredentials, client.account.signIn(email, "Closure-Original-55").failure())
        assertEquals(id, client.account.signIn(email, "Closure-Replacement-66").success().id)
        assertEquals(AccountDeletionStatus.DELETED, client.account.deleteAccount().success())
        assertEquals(AccountSession.Guest, client.account.session.value)
        assertEquals(DomainError.InvalidCredentials, client.account.signIn(email, "Closure-Replacement-66").failure())
    }

    private fun create(ownerId: UUID) = MutationIdentity(ownerId, UUID.randomUUID(), UUID.randomUUID())
}
