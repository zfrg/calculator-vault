package com.calculator.core.vault

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One row in an app list: what the vault UI needs to render an app
 * with its icon and label.
 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val icon: Drawable,
)

/**
 * Read-only queries over the device's package list.
 *
 * Uses the launcher intent to enumerate hideable apps (everything a
 * user could tap on in the app drawer) and the package archive APIs
 * to re-read an app from its APK backup after the real package is gone.
 *
 * Requires the QUERY_ALL_PACKAGES permission so `isInstalled` can also
 * see packages without a launcher icon when it re-checks hidden apps.
 */
@Singleton
class AppCatalog
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val packageManager: PackageManager
            get() = context.packageManager

        /** The host package; never offered as a hide candidate. */
        val selfPackageName: String
            get() = context.packageName

        /** Installed apps the user could launch, sorted by label. */
        fun launcherApps(): List<AppEntry> {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return packageManager
                .queryIntentActivities(intent, 0)
                .mapNotNull { resolve ->
                    val pkg = resolve.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPackageName) return@mapNotNull null
                    runCatching {
                        val info = packageManager.getPackageInfo(pkg, 0)
                        AppEntry(
                            packageName = pkg,
                            label = resolve.loadLabel(packageManager).toString(),
                            versionName = info.versionName,
                            icon = resolve.loadIcon(packageManager),
                        )
                    }.getOrNull()
                }.distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }

        /** True while [packageName] is installed in the system (not in the sandbox). */
        fun isInstalled(packageName: String): Boolean =
            runCatching { packageManager.getPackageInfo(packageName, 0) }.isSuccess

        /**
         * Reads identity, label and icon of an APK backup directory.
         *
         * After the original package is uninstalled the PackageManager
         * can no longer answer for it, so the vault reads the manifest
         * straight from the backed-up `base.apk` instead.
         *
         * @return The entry, or null when the backup is missing or unreadable.
         */
        fun loadBackup(backupDir: File): AppEntry? {
            val apk = File(backupDir, BASE_APK_NAME)
            if (!apk.exists()) return null
            val info = packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: return null
            val appInfo = info.applicationInfo ?: return null
            // Point the ApplicationInfo at the archive so the label and
            // icon resolve from the file rather than an installed path.
            appInfo.sourceDir = apk.absolutePath
            appInfo.publicSourceDir = apk.absolutePath
            return runCatching {
                AppEntry(
                    packageName = info.packageName,
                    label = packageManager.getApplicationLabel(appInfo).toString(),
                    versionName = info.versionName,
                    icon = packageManager.getApplicationIcon(appInfo),
                )
            }.getOrNull()
        }

        companion object {
            /** Backup file name for the base APK; split APKs keep their own names. */
            const val BASE_APK_NAME = "base.apk"
        }
    }
