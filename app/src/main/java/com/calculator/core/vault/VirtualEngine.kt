package com.calculator.core.vault

import com.fvbox.lib.FCore
import com.fvbox.lib.common.pm.InstallResult
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin, synchronous wrapper around the SpaceCore ([FCore]) API that the
 * vault uses.
 *
 * All calls are safe to make from any thread; the engine hops to its own
 * worker as needed. Every method is a no-op (or returns a failed
 * [InstallResult]) when [VirtualEngineBootstrap] did not succeed, so an
 * unsupported device degrades to "cannot run hidden apps" instead of
 * crashing the vault screen.
 *
 * The sandbox runs as Android user 0 - SpaceCore's demo creates its first
 * virtual user with id 0, and nothing in this app ever asks for a second
 * one.
 */
@Singleton
class VirtualEngine
    @Inject
    constructor() {
        /** True when the engine booted successfully on this device. */
        val isAvailable: Boolean
            get() = VirtualEngineBootstrap.isInitialized

        /**
         * Copies [apk] into the sandbox as an installed package.
         *
         * SpaceCore installs from storage, so the file must stay readable
         * for the duration of the call; the vault's backup directory is
         * app-private and always is.
         */
        fun install(apk: File): InstallResult =
            if (!isAvailable) {
                InstallResult().installError(ENGINE_UNAVAILABLE)
            } else {
                runCatching { FCore.get().installPackageAsUser(apk, USER_ID) }
                    .getOrElse { e -> InstallResult().installError(e.message ?: ENGINE_UNAVAILABLE) }
            }

        /** Opens [packageName] inside the sandbox. No-op when it was never installed there. */
        fun launch(packageName: String) {
            if (!isAvailable) return
            runCatching { FCore.get().launchApk(packageName, USER_ID) }
        }

        /** Removes [packageName] from the sandbox only; the system package is untouched. */
        fun uninstallFromSandbox(packageName: String) {
            if (!isAvailable) return
            runCatching { FCore.get().uninstallPackageAsUser(packageName, USER_ID) }
        }

        /** Wipes the sandboxed app's data (its private files and databases). */
        fun clearData(packageName: String) {
            if (!isAvailable) return
            runCatching { FCore.get().clearPackage(packageName, USER_ID) }
        }

        /** True when [packageName] is installed inside the sandbox. */
        fun isInstalledInSandbox(packageName: String): Boolean =
            isAvailable && runCatching { FCore.get().isInstalled(packageName, USER_ID) }.getOrDefault(false)

        companion object {
            /** SpaceCore's first virtual user id. */
            const val USER_ID = 0

            private const val ENGINE_UNAVAILABLE = "virtual engine unavailable"
        }
    }
