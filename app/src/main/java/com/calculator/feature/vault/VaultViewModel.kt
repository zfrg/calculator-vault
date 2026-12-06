package com.calculator.feature.vault

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calculator.R
import com.calculator.core.data.vault.HiddenApp
import com.calculator.core.data.vault.VaultRepository
import com.calculator.core.vault.ApkBackupStore
import com.calculator.core.vault.ApkExporter
import com.calculator.core.vault.AppCatalog
import com.calculator.core.vault.PinPolicy
import com.calculator.core.vault.VaultActions
import com.calculator.core.vault.VaultInstaller
import com.calculator.core.vault.VirtualEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * State and actions for the hidden space.
 *
 * The screen is a straight CRUD over three stores: [VaultRepository] for
 * what is hidden, [ApkBackupStore] for the APK files themselves, and the
 * device's package list for everything that could be hidden next. The
 * engine ([VirtualEngine]) and the installer ([VaultInstaller]) are only
 * ever talked to from here, so no other layer needs to know the app is
 * running inside a sandbox.
 */
@HiltViewModel
class VaultViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val vaultRepository: VaultRepository,
        private val catalog: AppCatalog,
        private val backupStore: ApkBackupStore,
        private val engine: VirtualEngine,
        private val installer: VaultInstaller,
        private val exporter: ApkExporter,
    ) : ViewModel() {
        private val _state = MutableStateFlow(VaultUiState(engineReady = engine.isAvailable))
        val state: StateFlow<VaultUiState> = _state.asStateFlow()

        /** New PIN held between the "type it" and "type it again" steps. */
        private var pendingNewPin: String? = null

        init {
            refresh()
            viewModelScope.launch {
                installer.results.collect { outcome ->
                    _state.update {
                        it.copy(
                            message =
                                if (outcome.success) R.string.vault_restore_done else R.string.vault_restore_failed,
                        )
                    }
                }
            }
        }

        /** Re-reads both lists; call on entry and whenever the installer returns. */
        fun refresh() {
            viewModelScope.launch {
                val metadata = vaultRepository.hiddenApps.first()
                val (hidden, candidates) = withContext(Dispatchers.Default) { buildLists(metadata) }
                _state.update {
                    it.copy(
                        loading = false,
                        hidden = hidden,
                        candidates = candidates,
                        engineReady = engine.isAvailable,
                    )
                }
            }
        }

        /** Turns the search field into a filter applied by the screen. */
        fun onSearch(query: String) = _state.update { it.copy(search = query) }

        /** Reports a one-off status string and consumes it. */
        fun consumeMessage() = _state.update { it.copy(message = null) }

        /** Opens the "are you sure?" dialog for hiding [app]. */
        fun askHide(app: VaultApp) = _state.update { it.copy(confirm = VaultConfirm(ConfirmAction.Hide, app)) }

        /** Opens the "are you sure?" dialog for dropping [app]'s backup. */
        fun askRemove(app: VaultApp) = _state.update { it.copy(confirm = VaultConfirm(ConfirmAction.Remove, app)) }

        /**
         * Writes [app]'s backup into Downloads.
         *
         * The exported copy is the escape hatch for a restore the
         * system refuses: the user can keep the file and install it
         * later from a file manager.
         */
        fun export(app: VaultApp) {
            viewModelScope.launch {
                val saved = exporter.export(app.packageName, app.label)
                _state.update {
                    it.copy(message = if (saved != null) R.string.vault_export_done else R.string.vault_export_failed)
                }
            }
        }

        /** Dismisses whatever confirmation is up. */
        fun dismissConfirm() = _state.update { it.copy(confirm = null) }

        /** Runs the action the open confirmation dialog was asking about. */
        fun confirm() {
            val confirm = _state.value.confirm ?: return
            dismissConfirm()
            when (confirm.action) {
                ConfirmAction.Hide -> hide(confirm.app)
                ConfirmAction.Remove -> removeBackup(confirm.app)
            }
        }

        /** Starts the restore flow for a hidden app. */
        fun restore(app: VaultApp) {
            if (!installer.canInstall()) {
                _state.update { it.copy(needsInstallPermission = true) }
                return
            }
            viewModelScope.launch {
                if (!installer.install(app.packageName)) {
                    _state.update { it.copy(message = R.string.vault_restore_failed) }
                }
            }
        }

        /** Leaves the "allow installs" screen the restore flow needs. */
        fun openInstallPermissionSettings() {
            _state.update { it.copy(needsInstallPermission = false) }
            installer.openInstallPermissionSettings()
        }

        /** Dismisses the install-permission dialog. */
        fun dismissInstallPermission() = _state.update { it.copy(needsInstallPermission = false) }

        /** Runs a hidden app inside the sandbox. */
        fun launch(app: VaultApp) {
            if (!engine.isAvailable) {
                _state.update { it.copy(message = R.string.vault_engine_unavailable) }
                return
            }
            engine.launch(app.packageName)
        }

        /** Opens the change-PIN dialog at the "current PIN" step. */
        fun changePin() {
            pendingNewPin = null
            _state.update { it.copy(changePin = ChangePinDialog(PinStep.VerifyCurrent)) }
        }

        /** Closes the change-PIN dialog, keeping whatever PIN is stored. */
        fun cancelChangePin() {
            pendingNewPin = null
            _state.update { it.copy(changePin = null) }
        }

        /**
         * Advances the change-PIN dialog with what the user just typed.
         *
         * The current PIN is verified first so a stolen, unlocked phone
         * cannot be re-keyed to the thief's own code.
         */
        fun submitPin(entry: String) {
            val dialog = _state.value.changePin ?: return
            viewModelScope.launch {
                when (dialog.step) {
                    PinStep.VerifyCurrent ->
                        if (vaultRepository.verifyPin(entry)) {
                            showPinStep(PinStep.EnterNew)
                        } else {
                            showPinError(R.string.vault_pin_wrong_current)
                        }
                    PinStep.EnterNew ->
                        if (!PinPolicy.isCandidate(entry)) {
                            showPinError(R.string.vault_pin_bad_length)
                        } else {
                            pendingNewPin = entry
                            showPinStep(PinStep.ConfirmNew)
                        }
                    PinStep.ConfirmNew ->
                        when {
                            pendingNewPin == null -> showPinStep(PinStep.VerifyCurrent)
                            pendingNewPin != entry -> showPinError(R.string.vault_pin_new_mismatch)
                            else -> {
                                vaultRepository.setPin(entry)
                                pendingNewPin = null
                                _state.update { it.copy(changePin = null, message = R.string.vault_pin_changed) }
                            }
                        }
                }
            }
        }

        private fun showPinStep(step: PinStep) = _state.update { it.copy(changePin = ChangePinDialog(step)) }

        private fun showPinError(
            @StringRes error: Int,
        ) =
            _state.update { current ->
                current.changePin?.let { current.copy(changePin = it.copy(error = error)) } ?: current
            }

        /**
         * Backs [app] up, records it, then hands the system its uninstall
         * confirmation.
         *
         * The uninstall itself is the user's tap: if they cancel, the row
         * simply stays in the "still installed" state and offers a way
         * back out of the vault entry.
         */
        private fun hide(app: VaultApp) {
            if (_state.value.busy) return
            viewModelScope.launch {
                _state.update { it.copy(busy = true) }
                try {
                    val info =
                        withContext(Dispatchers.IO) {
                            context.packageManager.getPackageInfo(app.packageName, 0)
                        }
                    val entry = backupStore.backup(info)
                    vaultRepository.addHiddenApp(entry)
                    withContext(Dispatchers.Main) { VaultActions.requestUninstall(context, app.packageName) }
                    _state.update { it.copy(busy = false) }
                    refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Log.w(TAG, "Hiding ${app.packageName} failed", e)
                    _state.update { it.copy(busy = false, message = R.string.vault_hide_failed) }
                }
            }
        }

        /** Drops the backup and the vault entry; the system package is untouched. */
        private fun removeBackup(app: VaultApp) {
            if (_state.value.busy) return
            viewModelScope.launch {
                _state.update { it.copy(busy = true) }
                try {
                    engine.uninstallFromSandbox(app.packageName)
                    withContext(Dispatchers.IO) { backupStore.delete(app.packageName) }
                    vaultRepository.removeHiddenApp(app.packageName)
                    _state.update { it.copy(busy = false) }
                    refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Log.w(TAG, "Dropping ${app.packageName} failed", e)
                    _state.update { it.copy(busy = false, message = R.string.vault_remove_failed) }
                }
            }
        }

        /**
         * Builds both lists in one pass over the package manager.
         *
         * Hidden rows prefer the live package for label and icon (the
         * common case right after a cancelled uninstall) and fall back to
         * reading them out of the backed-up APK once the package is gone.
         */
        private fun buildLists(metadata: List<HiddenApp>): Pair<List<VaultApp>, List<VaultApp>> {
            val installed = catalog.launcherApps().associateBy { it.packageName }
            val hidden =
                metadata
                    .map { meta ->
                        val live = installed[meta.packageName]
                        val archived =
                            if (live == null) catalog.loadBackup(backupStore.backupDir(meta.packageName)) else null
                        VaultApp(
                            packageName = meta.packageName,
                            label = live?.label ?: archived?.label ?: meta.label,
                            versionName = live?.versionName ?: archived?.versionName ?: meta.versionName,
                            icon = live?.icon ?: archived?.icon,
                            installedInSystem = catalog.isInstalled(meta.packageName),
                            hiddenAt = meta.hiddenAt,
                        )
                    }.sortedByDescending { it.hiddenAt }
            val alreadyHidden = metadata.map { it.packageName }.toSet()
            val candidates =
                installed.values
                    .filterNot { it.packageName in alreadyHidden }
                    .map {
                        VaultApp(
                            packageName = it.packageName,
                            label = it.label,
                            versionName = it.versionName,
                            icon = it.icon,
                            installedInSystem = true,
                        )
                    }.sortedBy { it.label.lowercase() }
            return hidden to candidates
        }

        private companion object {
            const val TAG = "VaultViewModel"
        }
    }
