package com.apkforge.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

data class InstalledApp(
    val label: String,
    val packageName: String,
    val versionName: String,
    val sourceApk: File,
    val isSystem: Boolean,
    val splitCount: Int = 0
)

object InstalledApps {

    fun list(ctx: Context, includeSystem: Boolean = false): List<InstalledApp> {
        val pm = ctx.packageManager
        val out = mutableListOf<InstalledApp>()
        try {
            val pkgs = pm.getInstalledPackages(0)
            for (p in pkgs) {
                val ai = p.applicationInfo ?: continue
                val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (isSys && !includeSystem) continue
                out.add(
                    InstalledApp(
                        label = ai.loadLabel(pm).toString(),
                        packageName = p.packageName,
                        versionName = p.versionName ?: "",
                        sourceApk = File(ai.sourceDir),
                        isSystem = isSys,
                        splitCount = ai.splitSourceDirs?.size ?: 0
                    )
                )
            }
        } catch (_: Exception) { }
        return out.sortedBy { it.label.lowercase() }
    }

    fun openApp(ctx: Context, packageName: String) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
    }

    /** FileProvider only serves this app's folders, so other files (e.g. /data/app) are copied first. */
    private fun shareableUri(ctx: Context, file: File, name: String): Uri {
        val authority = "com.apkforge.pro.fileprovider"
        val own = listOfNotNull(ctx.cacheDir, ctx.filesDir, ctx.getExternalFilesDir(null))
            .any { file.canonicalPath.startsWith(it.canonicalPath + File.separator) }
        val target = if (own && file.name == name) file
        else File(ctx.cacheDir, "share/$name").also { it.parentFile?.mkdirs(); file.copyTo(it, overwrite = true) }
        return FileProvider.getUriForFile(ctx, authority, target)
    }

    fun installApk(ctx: Context, apk: File, name: String = apk.name) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareableUri(ctx, apk, name), "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    fun uninstallApp(ctx: Context, packageName: String) {
        val uri = Uri.parse("package:$packageName")
        val intent = Intent(Intent.ACTION_DELETE, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    fun shareFile(ctx: Context, file: File, mime: String = "*/*", name: String = file.name) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, shareableUri(ctx, file, name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(intent, "Share").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
