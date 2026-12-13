package com.bhatkhao.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

/**
 * পেছনে চলা টাইমার।
 * সময় শেষ হলে:
 *  - লক মোড চালু থাকলে: কালো স্ক্রিনে "ভাত খাও" → ৫ সেকেন্ড পর মোবাইল লক।
 *    আনলক করলেও কালো স্ক্রিন থাকবে, বাবা/মায়ের PIN ছাড়া সরবে না।
 *  - লক মোড বন্ধ থাকলে: শুধু "ভাত খাও" নোটিফিকেশন।
 */
class TimerService : Service() {

    companion object {
        const val ACTION_START = "com.bhatkhao.START"
        const val ACTION_STOP = "com.bhatkhao.STOP"
        const val ACTION_SHOW_BLOCK = "com.bhatkhao.SHOW_BLOCK"

        private const val CH_TIMER = "timer"
        private const val CH_REMINDER = "reminder"
        private const val ID_TIMER = 1
        private const val ID_REMINDER = 2
        private const val LOCK_DELAY_MS = 5000L

        private val YOUTUBE_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.kids",
            "com.google.android.youtube.tv",
            "app.revanced.android.youtube"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var lastPkg: String? = null
    private var lastQuery = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (onTick()) handler.postDelayed(this, 1000)
        }
    }

    private val lockRunnable = Runnable { lockNow() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels()
        startInForeground(timerNotification("চালু আছে"))

        when (intent?.action) {
            ACTION_START -> {
                handler.removeCallbacks(tick)
                handler.removeCallbacks(lockRunnable)
                removeOverlay()
                Prefs.setBlocked(this, false)
                Prefs.setRemaining(this, Prefs.minutes(this) * 60)
                Prefs.setRunning(this, true)
                lastQuery = 0L
                lastPkg = null
                handler.post(tick)
            }
            ACTION_STOP -> {
                stopAll()
                return START_NOT_STICKY
            }
            ACTION_SHOW_BLOCK -> showBlock()
            else -> {
                // সিস্টেম সার্ভিস রিস্টার্ট করলে বা ফোন চালু হলে
                when {
                    Prefs.blocked(this) -> showBlock()
                    Prefs.running(this) -> {
                        handler.removeCallbacks(tick)
                        handler.post(tick)
                    }
                    else -> {
                        stopAll()
                        return START_NOT_STICKY
                    }
                }
            }
        }
        return START_STICKY
    }

    /** প্রতি সেকেন্ডে চলে। true ফেরত দিলে টাইমার চলতে থাকবে। */
    private fun onTick(): Boolean {
        if (!Prefs.running(this)) return false

        val shouldCount = if (Prefs.youtubeOnly(this)) isYoutubeOnScreen() else isScreenOn()
        var rem = Prefs.remaining(this)
        if (shouldCount) {
            rem -= 1
            Prefs.setRemaining(this, rem)
        }

        if (rem <= 0) {
            Prefs.setRunning(this, false)
            timeUp()
            return false
        }

        if (rem % 5 == 0 || rem <= 10) {
            val label = if (Prefs.youtubeOnly(this) && !shouldCount) " (YouTube বন্ধ, সময় থেমে আছে)" else ""
            updateTimerNotification("বাকি: ${formatTime(rem)}$label")
        }
        return true
    }

    private fun timeUp() {
        if (Prefs.lockMode(this)) {
            Prefs.setBlocked(this, true)
            showBlock()
        } else {
            showReminderNotification()
            stopAll()
        }
    }

    // ---------------- কালো "ভাত খাও" স্ক্রিন ----------------

    private fun showBlock() {
        updateTimerNotification("খাওয়ার সময়! মোবাইল লক করা আছে")

        if (!Settings.canDrawOverlays(this)) {
            // অনুমতি না থাকলে অন্তত লক করে দাও
            showReminderNotification()
            lockNow()
            return
        }

        if (overlay == null) {
            val ctx = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault)
            val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_block, null)

            val edtPin = v.findViewById<EditText>(R.id.edtPin)
            v.findViewById<Button>(R.id.btnUnlock).setOnClickListener {
                if (edtPin.text.toString() == Prefs.pin(this)) {
                    Toast.makeText(this, "খোলা হলো ✅", Toast.LENGTH_SHORT).show()
                    stopAll()
                } else {
                    edtPin.setText("")
                    Toast.makeText(this, "ভুল PIN", Toast.LENGTH_SHORT).show()
                }
            }

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE
            )
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN

            try {
                getSystemService(WindowManager::class.java).addView(v, lp)
                overlay = v
            } catch (e: Exception) {
                lockNow()
                return
            }
        }

        // লেখাটা দেখার জন্য কয়েক সেকেন্ড সময় দিয়ে তারপর লক
        handler.removeCallbacks(lockRunnable)
        handler.postDelayed(lockRunnable, LOCK_DELAY_MS)
    }

    private fun lockNow() {
        overlay?.findViewById<TextView>(R.id.txtSub)?.text = "আগে খাওয়া শেষ করো 🙂"
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(this, AdminReceiver::class.java)
        if (dpm.isAdminActive(admin)) {
            try {
                dpm.lockNow()
            } catch (e: SecurityException) {
            }
        }
    }

    private fun removeOverlay() {
        overlay?.let {
            try {
                getSystemService(WindowManager::class.java).removeView(it)
            } catch (e: Exception) {
            }
        }
        overlay = null
    }

    private fun stopAll() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(lockRunnable)
        Prefs.setRunning(this, false)
        Prefs.setBlocked(this, false)
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(lockRunnable)
        removeOverlay()
        super.onDestroy()
    }

    // ---------------- YouTube চলছে কিনা ----------------

    private fun isScreenOn(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive

    private fun isYoutubeOnScreen(): Boolean {
        if (!isScreenOn()) return false
        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        if (lastQuery == 0L) lastQuery = now - 60 * 60 * 1000L
        try {
            val events = usm.queryEvents(lastQuery, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                @Suppress("DEPRECATION")
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastPkg = e.packageName
                }
            }
            lastQuery = now
        } catch (e: Exception) {
        }
        return lastPkg in YOUTUBE_PACKAGES
    }

    // ---------------- নোটিফিকেশন ----------------

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_TIMER, "টাইমার", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDER, "ভাত খাও রিমাইন্ডার", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun timerNotification(text: String): Notification =
        Notification.Builder(this, CH_TIMER)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("ভাত খাও")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun updateTimerNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(ID_TIMER, timerNotification(text))
    }

    private fun showReminderNotification() {
        val n = Notification.Builder(this, CH_REMINDER)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("🍚 ভাত খাও")
            .setContentText("মোবাইল রাখো, আগে খাওয়া শেষ করো।")
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
        getSystemService(NotificationManager::class.java).notify(ID_REMINDER, n)
    }

    private fun startInForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_TIMER, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_TIMER, n)
        }
    }

    private fun formatTime(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)
}
