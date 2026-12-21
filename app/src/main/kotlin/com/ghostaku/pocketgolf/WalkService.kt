package com.ghostaku.pocketgolf

import android.app.*
import android.content.Intent
import android.os.IBinder
import golf.Stage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class WalkService : Service() {
    companion object {
        const val CHANNEL = "walk"
        val error = MutableStateFlow("")
        val running = MutableStateFlow(false)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val provider by lazy { StepProvider(this) }
    private val dao by lazy { GolfDb.get(this) }
    private var active: Pair<Long, Int>? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra("round", -1) ?: -1
        val shot = intent?.getIntExtra("shot", -1) ?: -1
        if (active == (id to shot)) return START_NOT_STICKY
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "球场漫步", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_flag)
            .setContentTitle("正在走向球位").setContentText("收起手机，注意脚下。轻触返回球场")
            .setOngoing(true).setContentIntent(open).build()
        try {
            startForeground(7, note)
        } catch (_: SecurityException) {
            fail()
            return START_NOT_STICKY
        }
        provider.stop()
        active = id to shot
        running.value = true
        scope.launch {
            // Reopening a suspended sensor session must never count the unobserved interval.
            val r = dao.change(id,shot) { if (it.stage == Stage.WALK) it.copy(source = "") else it }
            if (active != (id to shot)) return@launch
            if (r.id != id || r.shots != shot || r.stage != Stage.WALK) {
                stopSelf()
                return@launch
            }
            if (!provider.start { reading ->
                    scope.launch {
                        val next = dao.change(id, shot) { it.applyStep(reading) }
                        if (active == (id to shot) && (next.stage != Stage.WALK || next.id != id || next.shots != shot)) {
                            active = null
                            if (next.stage == Stage.ARRIVED && next.id == id && next.shots == shot) {
                                Feedback.arrive(this@WalkService)
                            }
                            provider.stop()
                            stopSelf()
                        }
                    }
                }) fail()
        }
        return START_NOT_STICKY
    }

    private fun fail() {
        error.value = "计步暂不可用，可使用辅助移动"
        stopSelf()
    }
    override fun onDestroy() {
        running.value = false
        provider.stop()
        scope.cancel()
        super.onDestroy()
    }
}
