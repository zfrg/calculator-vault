package com.calculator.core.vault

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes a hidden app's APK backup into the public Downloads folder.
 *
 * The in-app restore can fail even with a good backup - the system
 * refuses a downgrade, the installer rejects the signature - so the
 * user gets a copy they can keep and install later from any file
 * manager. The write goes through MediaStore: on Android 10 and later
 * a Downloads entry needs no storage permission, and the vault's
 * private storage is left untouched.
 *
 * A backup without splits exports as a plain `.apk` that a file
 * manager can install directly. A split backup is packed into one
 * `.zip`, because split APKs only install together and a single
 * archive is what split-installer tools expect.
 */
@Singleton
class ApkExporter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val backupStore: ApkBackupStore,
    ) {
        /**
         * Copies [packageName]'s backup into Downloads on [Dispatchers.IO].
         *
         * @param packageName package whose backup directory is exported.
         * @param label display name the exported file is named after;
         *   characters a file name cannot hold are replaced.
         * @return the name the file was saved under, or null when there
         *   is no backup or MediaStore refused the write.
         */
        suspend fun export(packageName: String, label: String): String? =
            withContext(Dispatchers.IO) {
                val base = backupStore.baseApk(packageName) ?: return@withContext null
                val splits = backupStore.splitApks(packageName)
                val name = safeName(label, packageName)
                if (splits.isEmpty()) {
                    write(name + APK_SUFFIX, APK_MIME_TYPE) { out ->
                        base.inputStream().use { input -> input.copyTo(out) }
                    }
                } else {
                    write(name + ZIP_SUFFIX, ZIP_MIME_TYPE) { out ->
                        ZipOutputStream(out).use { zip ->
                            (listOf(base) + splits).forEach { file ->
                                zip.putNextEntry(ZipEntry(file.name))
                                file.inputStream().use { input -> input.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                    }
                }
            }

        /**
         * Inserts [displayName] into Downloads and hands the stream to
         * [copy], deleting the entry again when the copy fails so a
         * half-written file never stays behind.
         */
        private fun write(
            displayName: String,
            mimeType: String,
            copy: (OutputStream) -> Unit,
        ): String? {
            val values =
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            return try {
                val out =
                    resolver.openOutputStream(uri) ?: run {
                        resolver.delete(uri, null, null)
                        return null
                    }
                out.use(copy)
                displayName
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Log.w(TAG, "Could not export $displayName to Downloads", e)
                resolver.delete(uri, null, null)
                null
            }
        }

        /** [label] trimmed to what a file name may contain, else [packageName]. */
        private fun safeName(
            label: String,
            packageName: String,
        ): String {
            val cleaned = label.replace(INVALID_NAME_CHARS, "_").trim().trim('.')
            return cleaned.ifEmpty { packageName }
        }

        private companion object {
            const val TAG = "ApkExporter"

            val INVALID_NAME_CHARS = Regex("[\\\\/:*?\"<>|]")

            const val APK_SUFFIX = ".apk"
            const val ZIP_SUFFIX = ".zip"
            const val APK_MIME_TYPE = "application/vnd.android.package-archive"
            const val ZIP_MIME_TYPE = "application/zip"
        }
    }
