package com.calculator.core.data.vault

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.calculator.core.data.di.VaultDataStore
import com.calculator.core.vault.PinHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistence for the two pieces of vault state: the unlock PIN and
 * the list of apps backed up inside the vault.
 *
 * The PIN is never stored raw - only a PBKDF2 hash produced by
 * [PinHasher] - so a leaked preferences file does not hand over the
 * password. Reads return a [Flow] so the calculator gate reacts to a
 * PIN being set or changed without restarting.
 */
interface VaultRepository {
    /** PBKDF2 hash of the configured PIN, or `null` before first-time setup. */
    val pinHash: Flow<String?>

    /** Apps currently backed up in the vault. */
    val hiddenApps: Flow<List<HiddenApp>>

    /** One-shot check used by the calculator's `=` gate before it decides first-run vs unlock. */
    suspend fun isPinSet(): Boolean

    /** Hashes [pin] and writes it as the new vault PIN. */
    suspend fun setPin(pin: String)

    /** True when [pin] matches the stored hash. Digest compare is constant-time. */
    suspend fun verifyPin(pin: String): Boolean

    /** Records a freshly backed-up app, or refreshes the entry if it is already known. */
    suspend fun addHiddenApp(app: HiddenApp)

    /** Drops the entry for [packageName]; the APK backup itself is removed by the caller. */
    suspend fun removeHiddenApp(packageName: String)
}

/**
 * [VaultRepository] backed by the `vault` DataStore file.
 *
 * Same contract as [com.calculator.core.data.settings.DataStoreSettingsRepository]:
 * read errors fall back to "no PIN / no apps" and write errors are logged
 * so a storage problem never crashes the calculator gate.
 */
@Singleton
class DataStoreVaultRepository
    @Inject
    constructor(
        @VaultDataStore private val dataStore: DataStore<Preferences>,
    ) : VaultRepository {
        override val pinHash: Flow<String?> = readFlow().map { it[Keys.PinHash] }

        override val hiddenApps: Flow<List<HiddenApp>> =
            readFlow().map { prefs -> decodeApps(prefs[Keys.HiddenApps]) }

        override suspend fun isPinSet(): Boolean = pinHash.first() != null

        override suspend fun setPin(pin: String) {
            val hash = PinHasher.hash(pin)
            safeEdit { it[Keys.PinHash] = hash }
        }

        override suspend fun verifyPin(pin: String): Boolean {
            val stored = pinHash.first() ?: return false
            return PinHasher.matches(pin, stored)
        }

        override suspend fun addHiddenApp(app: HiddenApp) {
            safeEdit { prefs ->
                val current = decodeApps(prefs[Keys.HiddenApps])
                val next = current.filterNot { it.packageName == app.packageName } + app
                prefs[Keys.HiddenApps] = encodeApps(next)
            }
        }

        override suspend fun removeHiddenApp(packageName: String) {
            safeEdit { prefs ->
                val current = decodeApps(prefs[Keys.HiddenApps])
                prefs[Keys.HiddenApps] = encodeApps(current.filterNot { it.packageName == packageName })
            }
        }

        // A read error (a corrupt file is already replaced by DataModule's
        // corruption handler) falls back to empty preferences instead of
        // crashing the calculator gate that observes this flow.
        private fun readFlow(): Flow<Preferences> =
            dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

        private fun decodeApps(raw: String?): List<HiddenApp> =
            raw?.let {
                runCatching { vaultJson.decodeFromString<List<HiddenApp>>(it) }
                    .getOrElse { e ->
                        Log.w(TAG, "Could not read the hidden-app list", e)
                        emptyList()
                    }
            } ?: emptyList()

        private fun encodeApps(apps: List<HiddenApp>): String = vaultJson.encodeToString(apps)

        // A failed write (disk full, file locked) loses that one change
        // instead of crashing the caller's coroutine.
        private suspend fun safeEdit(change: (MutablePreferences) -> Unit) {
            try {
                dataStore.edit(change)
            } catch (e: IOException) {
                Log.w(TAG, "Could not save vault state", e)
            }
        }

        private companion object {
            const val TAG = "VaultRepository"
        }

        /** Names of the two preferences the vault file holds. */
        private object Keys {
            val PinHash = stringPreferencesKey("pinHash")
            val HiddenApps = stringPreferencesKey("hiddenApps")
        }
    }

/** Shared codec for the hidden-app list; unknown fields are tolerated across app upgrades. */
private val vaultJson = Json { ignoreUnknownKeys = true }
