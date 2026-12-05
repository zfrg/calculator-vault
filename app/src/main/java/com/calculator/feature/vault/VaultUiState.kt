package com.calculator.feature.vault

import android.graphics.drawable.Drawable
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

/**
 * One row of the vault's app lists.
 *
 * @property packageName Package the row stands for; also the name of the
 *   backup directory inside the vault.
 * @property label Display name, read from the live package while it is
 *   installed and from the backed-up APK afterwards.
 * @property versionName Version string, used as the row's subtitle.
 * @property icon Icon for the row. Loaded once per refresh.
 * @property installedInSystem True while the package still exists on the
 *   device - i.e. the uninstall prompt was cancelled. Such a row is
 *   already backed up, so it offers "remove" instead of "hide" again.
 * @property hiddenAt Epoch millis of the backup, for ordering the hidden
 *   section newest-first.
 */
@Immutable
data class VaultApp(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val icon: Drawable?,
    val installedInSystem: Boolean,
    val hiddenAt: Long = 0L,
)

/** Which field the change-PIN dialog is currently asking for. */
enum class PinStep {
    /** Prove ownership of the existing PIN. */
    VerifyCurrent,

    /** Type the replacement. */
    EnterNew,

    /** Type the replacement a second time. */
    ConfirmNew,
}

/**
 * The change-PIN dialog, present only while it is open.
 *
 * @property step Field currently on screen.
 * @property error String resource explaining why the last entry was
 *   rejected, or `null` when there is nothing to report.
 */
@Immutable
data class ChangePinDialog(
    val step: PinStep,
    @param:StringRes val error: Int? = null,
)

/** Which destructive action a confirmation dialog is asking about. */
enum class ConfirmAction {
    /** Back the app up, then uninstall it from the system. */
    Hide,

    /** Throw the backup away; a hidden app cannot come back afterwards. */
    Remove,
}

/**
 * A confirmation dialog that is currently on screen.
 *
 * @property action What the "yes" button would do.
 * @property app The row it would do it to.
 */
@Immutable
data class VaultConfirm(
    val action: ConfirmAction,
    val app: VaultApp,
)

/**
 * UI state for the hidden-space screen.
 *
 * @property loading True until the first list of apps has been read.
 * @property hidden Apps currently recorded in the vault, newest first.
 * @property candidates Launcher apps that could be hidden next.
 * @property search Current search field text; filtering happens in the
 *   screen so typing stays free of coroutine round-trips.
 * @property busy True while a backup / uninstall / install is running.
 * @property message String resource of a one-off status to report, or
 *   `null`. Cleared when read.
 * @property confirm The confirmation dialog on screen, or `null`.
 * @property changePin The change-PIN dialog, or `null` when closed.
 * @property needsInstallPermission True when a restore was blocked
 *   because the user has not allowed installs from this app yet.
 * @property engineReady False when SpaceCore could not start on this
 *   device; the list still renders, but launching is disabled.
 */
@Immutable
data class VaultUiState(
    val loading: Boolean = true,
    val hidden: List<VaultApp> = emptyList(),
    val candidates: List<VaultApp> = emptyList(),
    val search: String = "",
    val busy: Boolean = false,
    @param:StringRes val message: Int? = null,
    val confirm: VaultConfirm? = null,
    val changePin: ChangePinDialog? = null,
    val needsInstallPermission: Boolean = false,
    val engineReady: Boolean = true,
)
