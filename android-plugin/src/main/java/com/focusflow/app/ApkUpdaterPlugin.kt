package com.focusflow.app

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin

@CapacitorPlugin(name = "ApkUpdater")
class ApkUpdaterPlugin : Plugin() {
    private var activeDownloadId: Long = -1L
    private var downloadReceiver: BroadcastReceiver? = null

    @PluginMethod
    fun getAppInfo(call: PluginCall) {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        val result = JSObject()
        result.put("versionCode", code)
        result.put("versionName", info.versionName ?: "1.0.0")
        call.resolve(result)
    }

    @PluginMethod
    fun downloadAndInstall(call: PluginCall) {
        val url = call.getString("url") ?: return call.reject("Missing APK URL")
        if (!url.startsWith("https://")) return call.reject("APK download must use HTTPS")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"))
            activity.startActivity(settingsIntent)
            return call.reject("Allow FocusFlow to install updates, then tap Update Now again.")
        }

        try {
            val fileName = (call.getString("fileName") ?: "FocusFlow-update.apk")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("FocusFlow update")
                .setDescription("Downloading the latest FocusFlow version")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            activeDownloadId = manager.enqueue(request)
            registerDownloadReceiver(manager)
            val result = JSObject()
            result.put("downloadId", activeDownloadId)
            result.put("message", "Download started. Android will ask you to confirm installation when it finishes.")
            call.resolve(result)
        } catch (error: Exception) {
            call.reject("Could not start APK download: ${error.message}", error)
        }
    }

    private fun registerDownloadReceiver(manager: DownloadManager) {
        downloadReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
                val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (completedId != activeDownloadId) return
                val uri = manager.getUriForDownloadedFile(completedId) ?: return
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try { context.startActivity(installIntent) } catch (_: Exception) { }
                try { context.unregisterReceiver(this) } catch (_: Exception) { }
                downloadReceiver = null
            }
        }
        downloadReceiver = receiver
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
    }

    override fun handleOnDestroy() {
        downloadReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
        downloadReceiver = null
        super.handleOnDestroy()
    }
}