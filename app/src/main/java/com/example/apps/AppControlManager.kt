package com.example.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.data.ControlledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class InstalledApkItem(
    val packageName: String,
    val displayName: String,
    val isSystemApp: Boolean,
    val icon: Drawable?
)

class AppControlManager(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    /**
     * Queries all launchable apps on Dispatchers.IO so UI scrolling remains lag-free.
     */
    suspend fun loadLaunchableApks(): List<InstalledApkItem> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        resolveInfos
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { appInfo ->
                InstalledApkItem(
                    packageName = appInfo.packageName,
                    displayName = pm.getApplicationLabel(appInfo).toString(),
                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
                )
            }
            .sortedWith(compareBy<InstalledApkItem> { it.isSystemApp }.thenBy { it.displayName.lowercase() })
    }

    /**
     * Reads package metadata from a user-selected .apk file via SAF without executing or loading code.
     */
    suspend fun inspectApkFromUri(uri: Uri): Result<ControlledAppInfo> = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "inspect_${System.currentTimeMillis()}.apk")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected APK file"))

            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(tempFile.absolutePath, 0)
            } ?: return@withContext Result.failure(IllegalArgumentException("Invalid APK package file"))

            val appInfo = pkgInfo.applicationInfo?.apply {
                sourceDir = tempFile.absolutePath
                publicSourceDir = tempFile.absolutePath
            }
            val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                ?: queryDisplayName(uri)
                ?: pkgInfo.packageName

            val isInstalled = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkgInfo.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgInfo.packageName, 0)
                }
                true
            }.getOrDefault(false)

            Result.success(
                ControlledAppInfo(
                    packageName = pkgInfo.packageName,
                    displayName = label,
                    voiceAlias = label.lowercase(),
                    isImportedApk = true,
                    requirePhonePassword = false,
                    isInstalledOnDevice = isInstalled
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            tempFile.delete()
        }
    }

    fun buildManualAppEntry(packageName: String, customName: String): ControlledAppInfo {
        val cleanPkg = packageName.trim()
        val resolvedName = runCatching {
            val info = pm.getApplicationInfo(cleanPkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrElse {
            customName.trim().ifEmpty { cleanPkg.substringAfterLast('.') }
        }
        val installed = runCatching { pm.getLaunchIntentForPackage(cleanPkg) != null }.getOrDefault(false)
        return ControlledAppInfo(
            packageName = cleanPkg,
            displayName = resolvedName,
            voiceAlias = resolvedName.lowercase(),
            isImportedApk = true,
            requirePhonePassword = false,
            isInstalledOnDevice = installed
        )
    }

    fun startApk(packageName: String): Boolean {
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.removeSuffix(".apk") else null
        }
    }
}
