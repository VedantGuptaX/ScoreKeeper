package com.dev.scorekeeper.di

import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.data.repository.AuthRepositoryImpl
import com.google.firebase.auth.FirebaseAuth
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module that provides implementations for repository interfaces.
 * This allows for injecting the interface and Hilt provides the concrete implementation.
 */
@Module
@InstallIn(SingletonComponent::class) // These dependencies live as long as the application
object RepositoryModule {

    /**
     * Provides a singleton instance of AuthRepository.
     * Hilt will automatically provide FirebaseAuth instance from AppModule.
     */
    @Provides
    @Singleton
    fun provideAuthRepository(firebaseAuth: FirebaseAuth): AuthRepository {
        return AuthRepositoryImpl(firebaseAuth)
    }

    // Add other repository provides functions here as needed later (e.g., MatchRepository)
}
    