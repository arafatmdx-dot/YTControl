package com.bhatkhao.app

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Device Admin: মোবাইল লক করার অনুমতি, আর সহজে আনইনস্টল ঠেকানো */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "এটা বন্ধ করলে \"ভাত খাও\" অ্যাপ মোবাইল লক করতে পারবে না।"
}
