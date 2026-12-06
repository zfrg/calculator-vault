package com.calculator.core.vault

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Result of one restore attempt, as reported by the package installer. */
data class InstallOutcome(
    val packageName: String,
    val success: Boolean,
    val message: String?,
)

/**
 * Hands a backed-up APK set back to the system package installer.
 *
 * A session (rather than an `ACTION_VIEW` intent) is what makes split
 * APKs restorable: `base.apk` plus every `split_*.apk` are committed
 * together, exactly the set Play originally delivered. The system still
 * shows its own confirmation - no app may install silently - and the
 * answer comes back through [VaultInstallReceiver].
 */
@Singleton
class VaultInstaller
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val backupStore: ApkBackupStore,
    ) {
        /** One-shot results of installs this process committed. */
        val results: SharedFlow<InstallOutcome> = Companion.status.asSharedFlow()

        /** True when the user has allowed this app to install packages. */
        fun canInstall(): Boolean = VaultActions.canInstallPackages(context)

        /** Opens the "allow from this source" screen for [canInstall]. */
        fun openInstallPermissionSettings() = VaultActions.openInstallPermissionSettings(context)

        /**
         * Commits a session containing every file of [packageName]'s
         * backup.
         *
         * @return false when there is nothing to restore or the session
         *   could not even be created; a session that was created reports
         *   its outcome through [results].
         */
        suspend fun install(packageName: String): Boolean = withContext(Dispatchers.IO) {
            val base = backupStore.baseApk(packageName) ?: return@withContext false
            val splits = backupStore.splitApks(packageName)
            try {
                val installer = context.packageManager.packageInstaller
                val params =
                    PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                        setAppPackageName(packageName)
                        setSize(base.length() + splits.sumOf { it.length() })
                    }
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.write(base)
                    splits.forEach { session.write(it) }
                    // FLAG_MUTABLE: the installer fills the status extras
                    // into this intent, which an immutable PendingIntent
                    // would drop.
                    val intent =
                        Intent(context, VaultInstallReceiver::class.java)
                            .putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, packageName)
                    val pending =
                        PendingIntent.getBroadcast(
                            context,
                            sessionId,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                        )
                    session.commit(pending.intentSender)
                }
                true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Log.w(TAG, "Could not start the restore session for $packageName", e)
                publish(InstallOutcome(packageName, false, e.message))
                false
            }
        }

        private fun PackageInstaller.Session.write(apk: File) {
            openWrite(apk.name, 0, apk.length()).use { out ->
                apk.inputStream().use { input -> input.copyTo(out) }
                fsync(out)
            }
        }

        // `internal` rather than private so VaultInstallReceiver, in the
        // same module, can hand its verdict back without an IPC hop.
        internal companion object {
            private const val TAG = "VaultInstaller"

            private val status: MutableSharedFlow<InstallOutcome> =
                MutableSharedFlow(extraBufferCapacity = 4)

            /** Called by [VaultInstallReceiver]; same process, so no IPC. */
            fun publish(outcome: InstallOutcome) {
                status.tryEmit(outcome)
            }
        }
    }

/**
 * Receives the package installer's verdict for a restore session and
 * republishes it as an [InstallOutcome].
 *
 * Declared in the manifest with `exported="false"`: only the system
 * installer (which holds the session's IntentSender) ever addresses it.
 */
class VaultInstallReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME).orEmpty()
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // The system wants the user to confirm first; it hands
                // over the activity to launch.
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                }
            }
            PackageInstaller.STATUS_SUCCESS ->
                VaultInstaller.publish(InstallOutcome(packageName, success = true, message = null))
            else ->
                VaultInstaller.publish(
                    InstallOutcome(
                        packageName,
                        success = false,
                        message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                    ),
                )
        }
    }
}
