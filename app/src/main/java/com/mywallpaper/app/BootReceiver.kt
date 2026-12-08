package com.mywallpaper.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Brings the ball back after a reboot or an app update, if it was switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (SettingsStore(context).ballEnabled && Settings.canDrawOverlays(context)) {
            BallService.start(context)
        }
    }
}
