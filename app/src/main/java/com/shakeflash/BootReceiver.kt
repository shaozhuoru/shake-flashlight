package com.shakeflash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机后恢复服务（需用户此前开启过，且小米已允许自启动） */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (MainActivity.prefsEnabled(context)) {
            runCatching { ShakeService.start(context) }
        }
    }
}