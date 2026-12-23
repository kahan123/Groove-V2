package com.groove.music.di

import com.groove.music.data.remote.lyrics.LrcLibClient
import com.groove.music.data.remote.stream.NewPipeStreamResolver
import com.groove.music.data.repository.LibraryRepositoryImpl
import com.groove.music.data.repository.MusicRepositoryImpl
import com.groove.music.data.repository.ProfileRepositoryImpl
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.repository.ProfileRepository
import com.groove.music.domain.repository.StreamResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindMusicRepository(impl: MusicRepositoryImpl): MusicRepository

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(impl: LibraryRepositoryImpl): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindLyricsRepository(impl: LrcLibClient): LyricsRepository

    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun bindStreamResolver(impl: NewPipeStreamResolver): StreamResolver
}
