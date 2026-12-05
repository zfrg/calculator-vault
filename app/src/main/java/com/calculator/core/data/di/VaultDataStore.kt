package com.calculator.core.data.di

import javax.inject.Qualifier

/**
 * Injects the DataStore that holds vault state (PIN hash + hidden apps).
 *
 * The app has two Preferences DataStores and Hilt resolves
 * `DataStore<Preferences>` by type alone, so without this qualifier the
 * vault repository and the settings repository would be handed the same
 * file.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class VaultDataStore
