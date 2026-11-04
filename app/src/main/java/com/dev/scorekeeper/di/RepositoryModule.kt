package com.dev.scorekeeper.di

import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.data.repository.AuthRepositoryImpl
import com.dev.scorekeeper.data.repository.MatchRepository
import com.dev.scorekeeper.data.repository.SwitchingMatchRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Binds repository interfaces to their implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindMatchRepository(impl: SwitchingMatchRepository): MatchRepository
}
