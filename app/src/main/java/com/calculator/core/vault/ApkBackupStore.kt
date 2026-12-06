package com.calculator.core.vault

import android.content.Context
import android.content.pm.PackageInfo
import android.util.Log
import com.calculator.core.data.vault.HiddenApp
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies the installed APK files of an app into the app's private
 * `filesDir/vault/<package>/` directory and back again.
 *
 * The backup is what makes the uninstall-based hiding reversible:
 * once the system package is gone, this directory is the only copy,
 * so writes are all-or-nothing (a failed copy deletes the partial
 * directory) and reads are guarded by existence checks.
 *
 * Split APKs are copied alongside `base.apk` so apps installed from
 * the Play Store restore with their per-density/per-ABI splits intact.
 */
@Singleton
class ApkBackupStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val clock: Clock,
    ) {
        private val rootDir: File
            get() = File(context.filesDir, ROOT_DIR_NAME)

        /** Directory holding every APK file of [packageName]'s backup. */
        fun backupDir(packageName: String): File = File(rootDir, packageName)

        /** True when a complete-looking backup exists for [packageName]. */
        fun hasBackup(packageName: String): Boolean = File(backupDir(packageName), AppCatalog.BASE_APK_NAME).exists()

        /**
         * Copies every installed APK of [info] into the vault and
         * returns the metadata entry to persist.
         *
         * @throws java.io.IOException when a file cannot be read or
         *   written; the caller surfaces it as a failed hide.
         */
        suspend fun backup(info: PackageInfo): HiddenApp = withContext(Dispatchers.IO) {
            val appInfo = checkNotNull(info.applicationInfo) { "Package has no application info" }
            val label = context.packageManager.getApplicationLabel(appInfo).toString()
            val dir = backupDir(info.packageName)
            if (dir.exists()) dir.deleteRecursively()
            check(dir.mkdirs() || dir.isDirectory) { "Could not create ${dir.path}" }
            try {
                File(appInfo.sourceDir).copyTo(File(dir, AppCatalog.BASE_APK_NAME), overwrite = true)
                appInfo.splitSourceDirs?.forEach { split ->
                    val name = File(split).name
                    File(split).copyTo(File(dir, name), overwrite = true)
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Log.w(TAG, "Backup failed for ${info.packageName}", e)
                dir.deleteRecursively()
                throw e
            }
            HiddenApp(
                packageName = info.packageName,
                label = label,
                versionName = info.versionName,
                hiddenAt = clock.millis(),
            )
        }

        /** Deletes the whole backup of [packageName]; irreversible for the user. */
        suspend fun delete(packageName: String) = withContext(Dispatchers.IO) {
            backupDir(packageName).deleteRecursively()
        }

        /** Resolves the backup's `base.apk`, or null when nothing is stored. */
        fun baseApk(packageName: String): File? =
            File(backupDir(packageName), AppCatalog.BASE_APK_NAME).takeIf { it.exists() }

        /** Split APK names stored next to the base APK, for install sessions. */
        fun splitApks(packageName: String): List<File> =
            backupDir(packageName)
                .listFiles { file -> file.isFile && file.name != AppCatalog.BASE_APK_NAME }
                ?.sortedBy { it.name }
                ?: emptyList()

        private companion object {
            const val TAG = "ApkBackupStore"
            const val ROOT_DIR_NAME = "vault"
        }
    }
