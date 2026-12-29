package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restores the background connection after a phone restart or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (SipKeepAliveService.isWanted(context)) SipKeepAliveService.start(context)
        }
    }
}
