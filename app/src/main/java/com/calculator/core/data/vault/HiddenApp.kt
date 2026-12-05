package com.calculator.core.data.vault

import kotlinx.serialization.Serializable

/**
 * Metadata for one app that has been moved into the vault.
 *
 * The entry only records what the launcher and the vault UI need after
 * the original package is gone from the system: identity, where the
 * APK backup lives inside the app's private storage, and when the app
 * was hidden. Whether the package is still installed in the system is
 * always re-checked live against [PackageManager], never stored, so a
 * cancelled uninstall prompt can never leave a stale flag behind.
 *
 * @property packageName The original package name; also the vault
 *   backup directory name.
 * @property label Human-readable app name captured at backup time.
 * @property versionName Version string captured at backup time, used
 *   as a subtitle when the package no longer exists to ask.
 * @property hiddenAt Epoch millis when the backup was written.
 */
@Serializable
data class HiddenApp(
    val packageName: String,
    val label: String,
    val versionName: String? = null,
    val hiddenAt: Long = 0L,
)
