package com.bhatkhao.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** মোবাইল রিস্টার্ট দিলেও টাইমার / কালো স্ক্রিন আবার চালু হবে */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Prefs.blocked(context) || Prefs.running(context)) {
            val i = Intent(context, TimerService::class.java)
            if (Prefs.blocked(context)) i.action = TimerService.ACTION_SHOW_BLOCK
            context.startForegroundService(i)
        }
    }
}
