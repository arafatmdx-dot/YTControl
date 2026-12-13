package com.bhatkhao.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * বাবা/মায়ের সেটিং স্ক্রিন। খুলতে PIN লাগে।
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var unlocked = false

    private lateinit var txtStatus: TextView
    private lateinit var edtMinutes: EditText
    private lateinit var swLock: Switch
    private lateinit var swYoutube: Switch

    private val statusUpdater = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Prefs.pin(this).isEmpty()) askNewPin(firstTime = true) else askPin()
    }

    // ---------------- PIN ----------------

    private fun pinField(hint: String) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        setPadding(48, 32, 48, 32)
    }

    private fun askPin() {
        val f = pinField("PIN লিখুন")
        AlertDialog.Builder(this)
            .setTitle("🔒 আব্বু/আম্মুর PIN")
            .setView(f)
            .setCancelable(false)
            .setPositiveButton("খুলুন") { _, _ ->
                if (f.text.toString() == Prefs.pin(this)) showMain()
                else {
                    Toast.makeText(this, "ভুল PIN", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            .setNegativeButton("বাতিল") { _, _ -> finish() }
            .show()
    }

    private fun askNewPin(firstTime: Boolean) {
        val f = pinField("নতুন PIN (কমপক্ষে ৪ সংখ্যা)")
        AlertDialog.Builder(this)
            .setTitle(if (firstTime) "প্রথমবার: একটা PIN ঠিক করুন" else "নতুন PIN")
            .setMessage("এই PIN বাচ্চাদের বলবেন না। সেটিং খুলতে আর কালো স্ক্রিন সরাতে এটা লাগবে।")
            .setView(f)
            .setCancelable(false)
            .setPositiveButton("সেভ") { _, _ ->
                val pin = f.text.toString()
                if (pin.length < 4) {
                    Toast.makeText(this, "কমপক্ষে ৪ সংখ্যা দিন", Toast.LENGTH_SHORT).show()
                    askNewPin(firstTime)
                } else {
                    Prefs.setPin(this, pin)
                    Toast.makeText(this, "PIN সেভ হয়েছে ✅", Toast.LENGTH_SHORT).show()
                    if (firstTime) showMain()
                }
            }
            .apply { if (!firstTime) setNegativeButton("বাতিল", null) else setNegativeButton("বের হন") { _, _ -> finish() } }
            .show()
    }

    // ---------------- মূল স্ক্রিন ----------------

    private fun showMain() {
        unlocked = true
        setContentView(R.layout.activity_main)

        txtStatus = findViewById(R.id.txtStatus)
        edtMinutes = findViewById(R.id.edtMinutes)
        swLock = findViewById(R.id.swLock)
        swYoutube = findViewById(R.id.swYoutube)

        edtMinutes.setText(Prefs.minutes(this).toString())
        swLock.isChecked = Prefs.lockMode(this)
        swYoutube.isChecked = Prefs.youtubeOnly(this)

        swLock.setOnCheckedChangeListener { _, on -> Prefs.setLockMode(this, on) }
        swYoutube.setOnCheckedChangeListener { _, on ->
            Prefs.setYoutubeOnly(this, on)
            if (on && !hasUsageAccess()) {
                Toast.makeText(this, "নিচে ৩ নম্বর অনুমতি (Usage access) দিন", Toast.LENGTH_LONG).show()
            }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startTimer() }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            startForegroundService(Intent(this, TimerService::class.java).setAction(TimerService.ACTION_STOP))
            Toast.makeText(this, "বন্ধ করা হলো", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnPermAdmin).setOnClickListener {
            startActivity(
                Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent())
                    .putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "সময় শেষ হলে মোবাইল লক করার জন্য এই অনুমতি লাগবে।"
                    )
            )
        }
        findViewById<Button>(R.id.btnPermUsage).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btnPermNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }
        findViewById<Button>(R.id.btnPermBattery).setOnClickListener {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        findViewById<Button>(R.id.btnChangePin).setOnClickListener { askNewPin(firstTime = false) }

        refreshPermissions()
        handler.post(statusUpdater)
    }

    private fun startTimer() {
        val min = edtMinutes.text.toString().trim().toIntOrNull()
        if (min == null || min < 1 || min > 300) {
            Toast.makeText(this, "১ থেকে ৩০০ মিনিটের মধ্যে দিন", Toast.LENGTH_SHORT).show()
            return
        }
        if (swLock.isChecked && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "কালো স্ক্রিনের জন্য ১ নম্বর অনুমতি দিন", Toast.LENGTH_LONG).show()
            return
        }
        if (swLock.isChecked && !isAdminActive()) {
            Toast.makeText(this, "লক করার জন্য ২ নম্বর অনুমতি দিন", Toast.LENGTH_LONG).show()
            return
        }
        if (swYoutube.isChecked && !hasUsageAccess()) {
            Toast.makeText(this, "YouTube গোনার জন্য ৩ নম্বর অনুমতি দিন", Toast.LENGTH_LONG).show()
            return
        }

        Prefs.setMinutes(this, min)
        Prefs.setLockMode(this, swLock.isChecked)
        Prefs.setYoutubeOnly(this, swYoutube.isChecked)

        startForegroundService(Intent(this, TimerService::class.java).setAction(TimerService.ACTION_START))
        Toast.makeText(this, "$min মিনিটের টাইমার চালু ✅", Toast.LENGTH_SHORT).show()
        // সেটিং স্ক্রিন বন্ধ, যাতে বাচ্চারা না বদলাতে পারে
        finish()
    }

    private fun refreshStatus() {
        if (!unlocked) return
        val rem = Prefs.remaining(this)
        txtStatus.text = when {
            Prefs.blocked(this) -> "🔒 এখন \"ভাত খাও\" স্ক্রিন চলছে"
            Prefs.running(this) -> "⏱ চলছে — বাকি %d:%02d".format(rem / 60, rem % 60)
            else -> "বন্ধ আছে"
        }
    }

    private fun refreshPermissions() {
        if (!unlocked) return
        fun mark(ok: Boolean) = if (ok) "✅" else "❌"
        findViewById<Button>(R.id.btnPermOverlay).text =
            "${mark(Settings.canDrawOverlays(this))}  ১. অন্য অ্যাপের উপরে দেখানো (কালো স্ক্রিন)"
        findViewById<Button>(R.id.btnPermAdmin).text =
            "${mark(isAdminActive())}  ২. মোবাইল লক করার অনুমতি (Device Admin)"
        findViewById<Button>(R.id.btnPermUsage).text =
            "${mark(hasUsageAccess())}  ৩. Usage access (YouTube-এর সময় গোনা)"
        findViewById<Button>(R.id.btnPermNotif).text =
            "${mark(hasNotifPermission())}  ৪. নোটিফিকেশন"
        findViewById<Button>(R.id.btnPermBattery).text =
            "${mark(isBatteryUnrestricted())}  ৫. ব্যাটারি সেভার থেকে বাদ দিন"
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusUpdater)
        super.onDestroy()
    }

    // ---------------- অনুমতি চেক ----------------

    private fun adminComponent() = ComponentName(this, AdminReceiver::class.java)

    private fun isAdminActive(): Boolean =
        getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent())

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun hasNotifPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= 33)
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else true

    private fun isBatteryUnrestricted(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissions()
    }
}
