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
    internal fun camera()=CameraMode.entries.find { it.name==prefs.getString("camera",null) } ?: CameraMode.AUTO
    internal fun camera(mode:CameraMode) { prefs.edit { putString("camera",mode.name) } }
    fun enabled(key: String) = prefs.getBoolean(key, key == "sound" || key == "haptic")
    fun set(key: String, value: Boolean) { prefs.edit { putBoolean(key, value) } }

}

object Feedback {
    fun play(context: MainActivity, length: Long = 28, tone: Int = ToneGenerator.TONE_PROP_BEEP) {
        val opt = context.prefs
        if (length > 0 && opt.enabled("haptic")) {
            @Suppress("DEPRECATION")
            val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
                else context.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(length, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (opt.enabled("sound")) context.cupAudio.tone(tone)
    }
    fun arrive(context: MainActivity) = play(context, 75, ToneGenerator.TONE_PROP_ACK)
}

class CupAudio(private val activity:MainActivity) {
    private val output=android.media.SoundPool.Builder().setMaxStreams(3)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_GAME)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val sounds=listOf(R.raw.lip,R.raw.plunk,R.raw.birdie,R.raw.ace).associateWith {
        output.load(activity,it,1)
    }
    fun cue(resource:Int,ms:Long=0) {
        if(!activity.hasWindowFocus()) return
        if(activity.prefs.enabled("sound")) output.play(sounds.getValue(resource),.84f,.84f,1,0,1f)
        if(ms>0 && activity.prefs.enabled("haptic")) {
            @Suppress("DEPRECATION")
            val vibrator=if(Build.VERSION.SDK_INT>=31)
                activity.getSystemService(VibratorManager::class.java).defaultVibrator
                else activity.getSystemService(Vibrator::class.java)
            vibrator?.vibrate(VibrationEffect.createOneShot(ms,VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
    private val audioThread=lazy { HandlerThread("Golf cues").apply { start() } }
    private val cues by lazy { Handler(audioThread.value.looper) }
    private var player:ToneGenerator?=null
    fun tone(id:Int) {
        cues.post {
            runCatching {
                val p=player ?: ToneGenerator(AudioManager.STREAM_MUSIC,50).also { player=it }
                p.startTone(id,130)
            }
        }
    }
    fun close() {
        if(audioThread.isInitialized()) {
            cues.post { player?.release() }
            audioThread.value.quitSafely()
        }
        output.release()
    }
}
