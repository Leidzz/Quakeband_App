package com.example.quickband.di

import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.auth.AuthRepositoryImpl
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module that provides application-scoped (singleton) dependencies.
 *
 * Firebase instances are created once here and reused throughout the app.
 * Repository bindings map interfaces → concrete implementations so ViewModels
 * only depend on the interface, keeping them testable.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    // ── Repository bindings (Binds = zero-overhead, no wrapper object) ────────

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    internal abstract fun bindBleRepository(impl: com.example.quickband.data.ble.AndroidBleRepository): com.example.quickband.data.ble.BleRepository

    companion object {

        // ── Firebase singletons ───────────────────────────────────────────────

        @Provides
        @Singleton
        fun provideFirebaseAuth(): FirebaseAuth = FirebaseAuth.getInstance()

        @Provides
        @Singleton
        fun provideFirebaseFirestore(): FirebaseFirestore = FirebaseFirestore.getInstance()
    }
}