package com.bhatkhao.app

import android.content.Context
import android.content.SharedPreferences

/** সব সেটিং এক জায়গায় সেভ থাকে */
object Prefs {
    private fun p(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("bhatkhao", Context.MODE_PRIVATE)

    fun pin(c: Context): String = p(c).getString("pin", "") ?: ""
    fun setPin(c: Context, v: String) = p(c).edit().putString("pin", v).apply()

    fun minutes(c: Context): Int = p(c).getInt("minutes", 20)
    fun setMinutes(c: Context, v: Int) = p(c).edit().putInt("minutes", v).apply()

    /** true = সময় শেষে কালো স্ক্রিন + লক; false = শুধু নোটিফিকেশন */
    fun lockMode(c: Context): Boolean = p(c).getBoolean("lockMode", true)
    fun setLockMode(c: Context, v: Boolean) = p(c).edit().putBoolean("lockMode", v).apply()

    /** true = শুধু YouTube খোলা থাকলে সময় গোনা হবে */
    fun youtubeOnly(c: Context): Boolean = p(c).getBoolean("youtubeOnly", false)
    fun setYoutubeOnly(c: Context, v: Boolean) = p(c).edit().putBoolean("youtubeOnly", v).apply()

    fun running(c: Context): Boolean = p(c).getBoolean("running", false)
    fun setRunning(c: Context, v: Boolean) = p(c).edit().putBoolean("running", v).apply()

    fun remaining(c: Context): Int = p(c).getInt("remaining", 0)
    fun setRemaining(c: Context, v: Int) = p(c).edit().putInt("remaining", v).apply()

    /** true = এখন "ভাত খাও" কালো স্ক্রিন দেখানো চলছে */
    fun blocked(c: Context): Boolean = p(c).getBoolean("blocked", false)
    fun setBlocked(c: Context, v: Boolean) = p(c).edit().putBoolean("blocked", v).apply()
}
