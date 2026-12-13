package com.soundscape.app.core.data

import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.TrackSearcher
import com.soundscape.app.core.domain.repository.VisiblePlacesReader
import com.soundscape.app.core.data.cache.OfflineFirstVisiblePlaces
import com.soundscape.app.core.data.cache.OfflineFirstTrackSearcher
import com.soundscape.app.core.domain.repository.VisiblePlacesCache
import com.soundscape.app.core.domain.repository.TrackSearchCache
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.domain.usecase.PasswordRecovery
import com.soundscape.app.core.domain.repository.AuthRepository
import com.soundscape.app.core.domain.repository.PlaylistGenerator
import com.soundscape.app.core.domain.repository.PlaylistRepository
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.AccessTokenProvider
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.MusicPinRepository
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.DiaryRepository
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.JourneyRepository
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.ShareRepository
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.core.domain.repository.EditorialPublication
import com.soundscape.app.core.domain.repository.EditorialRepository
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.ProfileEditor
import com.soundscape.app.core.domain.repository.TrackCatalog
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds abstract fun globalSearch(reader: RemoteGlobalSearchRepository): GlobalSearchRepository
    @Binds abstract fun visible(reader: OfflineFirstVisiblePlaces): VisiblePlacesReader
    @Binds abstract fun search(searcher: OfflineFirstTrackSearcher): TrackSearcher
    @Binds abstract fun mapCache(reader: OfflineFirstVisiblePlaces): VisiblePlacesCache
    @Binds abstract fun trackCache(reader: OfflineFirstTrackSearcher): TrackSearchCache
    @Binds abstract fun generation(reader: RemotePlaylistGeneration): PlaylistGenerator
    /** Resolves the full playlist library contract. */
    @Binds abstract fun playlistLibrary(repository: RemotePlaylistLibrary): PlaylistLibrary
    @Binds abstract fun playlistWriter(repository: RemotePlaylistLibrary): PlaylistRepository
    @Binds abstract fun trackMetadata(reader: RemotePlaylistGeneration): TrackMetadataReader
    @Binds abstract fun playlistReader(reader: RemotePlaylistReader): PlaylistReader
    @Binds abstract fun playbackSourceResolver(resolver: RemotePlaybackSourceResolver): PlaybackSourceResolver
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AccountDataModule {
    /** Resolves profile edits and avatar staging. */
    @Binds abstract fun profileEditor(editor: RemoteProfileEditor): ProfileEditor

    /** Exposes the full account lifecycle while sharing the existing profile session. */
    @Binds abstract fun account(repository: RemoteAccountRepository): AccountRepository
    @Binds abstract fun passwordRecovery(repository: SupabasePasswordRecovery): PasswordRecovery
    @Binds abstract fun auth(session: SupabaseProfileSession): AuthRepository
    @Binds abstract fun profileRepository(repository: RemoteProfileRepository): ProfileRepository
    @Binds abstract fun session(session: SupabaseProfileSession): ProfileSession
    @Binds abstract fun tokens(session: SupabaseProfileSession): AccessTokenProvider
}

/** Maps content interfaces and their legacy entry points to the same adapters. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ContentDataModule {
    /** Resolves ordered PIN and EVENT photo identity. */
    @Binds abstract fun photoGallery(reader: RemotePhotoGalleryReader): PhotoGalleryReader

    /** Resolves the JSON sharing port. */
    @Binds abstract fun share(repository: RemoteShares): ShareRepository

    /** Resolves the social and collection port. */
    @Binds abstract fun social(repository: RemoteSocial): SocialRepository

    @Binds abstract fun musicPins(repository: RemoteMusicPins): MusicPins
    @Binds abstract fun musicPinRepository(repository: RemoteMusicPins): MusicPinRepository
    @Binds abstract fun musicDiary(repository: RemoteMusicDiary): MusicDiary
    @Binds abstract fun diaryRepository(repository: RemoteMusicDiary): DiaryRepository
    @Binds abstract fun musicJourneys(repository: RemoteMusicJourneys): MusicJourneys
    @Binds abstract fun journeyRepository(repository: RemoteMusicJourneys): JourneyRepository

}


/** Resolves server-backed discovery and editorial ports. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DiscoveryDataModule {
    /** Map card projection for search. */
    @Binds abstract fun placeCards(repository: RemoteMusicPlaces): PlaceCards

    /** Public map, nearby reads and discovery. */
    @Binds abstract fun places(repository: RemoteMusicPlaces): MusicPlaceRepository

    /** Exact recording reads and track search. */
    @Binds abstract fun tracks(repository: RemoteTrackCatalog): TrackCatalog

    /** Staff draft operations. */
    @Binds abstract fun editorial(repository: RemoteEditorial): EditorialRepository

    /** Revision-specific owner publication. */
    @Binds abstract fun publication(repository: RemoteEditorial): EditorialPublication
}
