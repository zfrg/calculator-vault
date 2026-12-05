package com.calculator.core.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * System-facing actions the vault performs on behalf of the user:
 * launching the uninstall confirmation for another package, and
 * handing a backed-up APK to the package installer.
 *
 * Android gives no app the right to uninstall or install silently,
 * so both paths are system dialogs the user confirms. This object
 * only builds the intents; the ViewModel reacts to the return trip.
 */
object VaultActions {
    /** Authority suffix for the FileProvider that shares APK backups. */
    const val FILE_PROVIDER_SUFFIX = ".vault.provider"

    /**
     * Opens the system "uninstall this app?" dialog for [packageName].
     *
     * ACTION_DELETE is the supported route for one app requesting the
     * removal of another; the user's tap on "Uninstall" is what makes
     * the package actually disappear from the launcher.
     */
    fun requestUninstall(
        context: Context,
        packageName: String,
    ) {
        val intent =
            Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * Intent that asks the installer to reinstall [apkFile] from the
     * backup, with the FileProvider URI the installer reads through.
     */
    fun restoreIntent(
        context: Context,
        apkFile: File,
    ): Intent {
        val uri =
            FileProvider.getUriForFile(context, context.packageName + FILE_PROVIDER_SUFFIX, apkFile)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** True when the user has granted this app the right to install packages. */
    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** Opens the per-app "allow from this source" screen for the restore flow. */
    fun openInstallPermissionSettings(context: Context) {
        val intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
}
