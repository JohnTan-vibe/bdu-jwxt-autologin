package com.jwxt.express.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.CookieManager
import androidx.core.content.FileProvider
import java.io.File

/**
 * Android package installer helpers that flush WebView cookies before triggering an in-place upgrade.
 */
object ApkInstaller {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun updatesCacheDir(context: Context): File = File(context.cacheDir, "updates")

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun createInstallPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    /**
     * Persists WebView cookies and launches Android's system package installer for [apkFile].
     */
    fun launchApkInstall(context: Context, apkFile: File): Boolean {
        if (!apkFile.isFile) return false
        runCatching { CookieManager.getInstance().flush() }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Opens an HTTPS URL in the user's default browser.
     */
    fun openExternalUrl(context: Context, url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
