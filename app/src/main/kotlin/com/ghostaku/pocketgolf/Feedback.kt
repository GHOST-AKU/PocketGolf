package com.ghostaku.pocketgolf

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import golf.*
import androidx.core.content.edit

class Options(context: Context) {
    private val prefs = context.getSharedPreferences("controls", Context.MODE_PRIVATE)
    fun enabled(key: String) = prefs.getBoolean(key, key == "sound" || key == "haptic")
    fun set(key: String, value: Boolean) { prefs.edit { putBoolean(key, value) } }

    fun save(c: Calibration) {
        prefs.edit { putString("profile1:${c.left}", listOf(c.axis.x,c.axis.y,c.axis.z,c.speed,c.span).joinToString(",")) }
    }
    fun clear() { prefs.edit { remove("profile1:true").remove("profile1:false") } }
    fun load(left: Boolean): Calibration? {
        val values = prefs.getString("profile1:$left",null)?.split(",")?.mapNotNull { it.toDoubleOrNull() }
        if (values == null || values.size != 5) return null
        return Calibration(V(values[0],values[1],values[2]),values[3],values[4],left)
    }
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
