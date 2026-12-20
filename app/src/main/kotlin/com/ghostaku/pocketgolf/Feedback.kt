package com.ghostaku.pocketgolf

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import androidx.core.content.edit

class Options(context: Context) {
    private val prefs = context.getSharedPreferences("controls", Context.MODE_PRIVATE)
    fun selected(id:Long):golf.Club? {
        if (prefs.getLong("clubHole", -1)!=id) return null
        return golf.Club.entries.find { it.name==prefs.getString("club",null) }
    }
    fun select(id:Long,club:golf.Club) {
        prefs.edit { putLong("clubHole",id); putString("club",club.name) }
    }
    fun enabled(key: String) = prefs.getBoolean(key, key == "sound" || key == "haptic")
    fun set(key: String, value: Boolean) { prefs.edit { putBoolean(key, value) } }

}

object Feedback {
    fun play(context: Context, length: Long = 28, tone: Int = ToneGenerator.TONE_PROP_BEEP) {
        val opt = Options(context)
        if (length > 0 && opt.enabled("haptic")) {
            @Suppress("DEPRECATION")
            val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
                else context.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(length, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (opt.enabled("sound")) runCatching {
            val player = ToneGenerator(AudioManager.STREAM_MUSIC, 50)
            player.startTone(tone, 130)
            Handler(Looper.getMainLooper()).postDelayed({ player.release() }, 220)
        }
    }
    fun arrive(context: Context) = play(context, 75, ToneGenerator.TONE_PROP_ACK)
}
