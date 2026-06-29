package com.example.streamsharehost.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object PlayerUtils {

    private const val VLC_PACKAGE = "org.videolan.vlc"

    fun isVlcInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(VLC_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openVlcInstallPage(context: Context) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$VLC_PACKAGE"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$VLC_PACKAGE"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchExternalPlayer(context: Context, videoUrl: String, title: String, subtitleUrl: String? = null) {
        val uri = Uri.parse(videoUrl)
        
        // List of popular player packages on Android TV & Mobile
        val playerPackages = listOf(
            "org.videolan.vlc",              // VLC
            "com.mxtech.videoplayer.ad",     // MX Player Free
            "com.mxtech.videoplayer.pro",    // MX Player Pro
            "org.nova.video",                // Nova Video Player
            "org.xbmc.kodi",                 // Kodi
            "com.instantbits.android.cast"   // Web Video Caster
        )
        
        var targetPackage: String? = null
        val pm = context.packageManager
        
        for (pkg in playerPackages) {
            try {
                pm.getPackageInfo(pkg, 0)
                targetPackage = pkg
                android.util.Log.d("PlayerUtils", "Found installed external player: $pkg")
                break
            } catch (_: Exception) {}
        }
        
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            putExtra("title", title)
            putExtra("android.intent.extra.TITLE", title)
            
            if (!subtitleUrl.isNullOrEmpty()) {
                val subUri = Uri.parse(subtitleUrl)
                // For VLC
                putExtra("subtitles_location", subUri.toString())
                // Grant permission to read the subtitle URI if it's a content URI
                if (subUri.scheme == "content") {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                // For MX Player
                val subsUris = arrayOf(subUri)
                putExtra("subs", subsUris)
                putExtra("subs.enable", subsUris)
            }
            
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPackage != null) {
                setPackage(targetPackage)
            }
        }
        
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            android.util.Log.e("PlayerUtils", "Failed to launch targeted player: $targetPackage", e)
            if (targetPackage != null) {
                // If package launch failed, try implicit intent as fallback
                try {
                    intent.setPackage(null)
                    context.startActivity(intent)
                    return
                } catch (e2: Exception) {
                    android.util.Log.e("PlayerUtils", "Failed to launch implicit intent fallback", e2)
                }
            }
            Toast.makeText(
                context, 
                "Please install VLC or MX Player from the Play Store to play this format.", 
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
