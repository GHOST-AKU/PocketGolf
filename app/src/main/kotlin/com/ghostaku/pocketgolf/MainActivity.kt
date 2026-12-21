package com.ghostaku.pocketgolf

import android.Manifest
import android.content.Intent
import android.media.ToneGenerator
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import golf.*
import kotlinx.coroutines.*
import kotlin.math.hypot

enum class Panel { MAP, SAFETY, SENSOR, TOUCH, FLIGHT, PAUSE, BAG, GUIDE, REVIEW }
data class Flight(val from: Round, val shot: Shot)

class MainActivity : ComponentActivity() {
    private val store by lazy { GolfDb.get(this) }
    private val input by lazy { SensorAdapter(this) }
    private val provider by lazy { StepProvider(this) }
    private val service get() = Intent(this, WalkService::class.java)
    val prefs by lazy { Options(this) }
    var round by mutableStateOf<Round?>(null)
        private set
    var panel by mutableStateOf(Panel.MAP)
        private set
    var aim by mutableDoubleStateOf(0.0)
    var club by mutableStateOf(Club.CHIP)
        private set
    var series by mutableIntStateOf(0)
        private set
    var lastPractice by mutableStateOf<Shot?>(null)
        private set
    var practice by mutableStateOf(false)
        private set
    var review by mutableStateOf<Flight?>(null)
        private set
    fun bag() { if (round?.stage==Stage.PLAY) panel = Panel.BAG }
    fun guide() { if (round?.stage==Stage.PLAY) panel = Panel.GUIDE }
    fun choose(value:Club) {
        val holeId=round?.id ?: return
        club = value
        prefs.select(holeId,value)
        hint = ""
        panel = Panel.MAP
    }
    val canSwing get() = input.available

    fun startPractice() {
        if (panel!=Panel.SAFETY) return
        practice=true
        action()
    }
    fun rehearse(on: Boolean) {
        practice = on
        hint = ""
        panel = Panel.MAP
    }
    var meter by mutableStateOf(Meter())
        private set
    var flight by mutableStateOf<Flight?>(null)
        private set
    var touch by mutableStateOf(false)
    var left by mutableStateOf(false)
    var reduced by mutableStateOf(false)
    var debug by mutableStateOf(false)
    var hint by mutableStateOf("")
    var trace by mutableStateOf(emptyList<Float>())
    var power by mutableDoubleStateOf(0.0)
        private set
    private var timer: Job? = null
    private var active = false
    private var asked = false
    private var committed = false
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) ensureWalking()
        else WalkService.error.value = "未授予计步权限，可辅助移动"
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val light = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        touch = prefs.enabled("touch") || !input.available
        left = prefs.enabled("left")
        reduced = prefs.enabled("reduced")
        lifecycleScope.launch {
            store.change(-1,-1) { it }
            store.watch().collect { saved ->
                val next = saved?.round ?: return@collect
                if (next.stage != Stage.WALK) {
                    asked = false
                    WalkService.error.value = ""
                }
                if (round?.id!=next.id) {
                    club=prefs.selected(next.id) ?: if(next.holeIndex==0) Club.CHIP else Club.DRIVER
                }
                round = next
                if (panel == Panel.MAP && next.stage == Stage.WALK) ensureWalking()
            }
        }
        setContent { PocketGolf(this) }
    }

    override fun onResume() {
        super.onResume()
        active = true
        ensureWalking()
    }

    override fun onDestroy() {
        input.stop()
        super.onDestroy()
    }

    override fun onPause() {
        active = false
        if (panel == Panel.SENSOR || panel == Panel.TOUCH) cancel()
        super.onPause()
    }

    private fun ensureWalking() {
        val r = round ?: return
        if (!active || r.stage != Stage.WALK || panel != Panel.MAP) return
        if (!provider.available) { WalkService.error.value = "设备无计步传感器"; return }
        if (!provider.permitted) {
            if (!asked) {
                asked = true
                request.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            } else WalkService.error.value = "需要计步权限"
            return
        }
        if (!WalkService.running.value && WalkService.error.value.isEmpty()) {
            try {
                startForegroundService(service.putExtra("round", r.id).putExtra("shot", r.shots))
            } catch (_: RuntimeException) { WalkService.error.value = "计步服务未启动" }
        }
    }

    fun retryWalking() {
        asked = false
        WalkService.error.value = ""
        ensureWalking()
    }

    fun assist() {
        val r = round ?: return
        if (r.stage != Stage.WALK) return
        stopService(service)
        lifecycleScope.launch {
            store.change(r.id,r.shots) {
                if (it.stage == Stage.WALK) it.copy(stage = Stage.ARRIVED, assisted = true) else it
            }
            Feedback.arrive(this@MainActivity)
        }
    }

    private val lessonKey get() = if (club==Club.PUTTER) "puttLesson5" else "swingLesson5"

    fun action() {
        val r = round ?: return
        when (panel) {
            Panel.PAUSE -> resumePlay()
            Panel.SAFETY -> {
                if (!canSwing) { cancel(); return }
                if (touch) {
                    touch=false
                    prefs.set("touch",false)
                }
                prefs.set(lessonKey,true)
                begin()
            }
            Panel.SENSOR -> if (meter.phase == Phase.REJECTED) begin()
            Panel.TOUCH -> if (meter.phase == Phase.AIM) moveRing(0.0,0.0)
                else if (meter.phase == Phase.ARMED) release(true)
            Panel.MAP -> when (r.stage) {
                Stage.PLAY -> if (touch || prefs.enabled(lessonKey)) begin() else panel = Panel.SAFETY
                Stage.WALK -> Unit
                Stage.ARRIVED, Stage.WON -> lifecycleScope.launch {
                    store.change(r.id,r.shots) {
                        when (it.stage) {
                            Stage.ARRIVED -> it.copy(stage = Stage.PLAY)
                            Stage.WON -> it.next(maxOf(System.currentTimeMillis(),it.id+1))
                            else -> it
                        }
                    }
                    aim = 0.0
                    hint = ""
                }
            }
            else -> Unit
        }
    }

    fun cancel() {
        timer?.cancel()
        input.stop()
        power = 0.0
        if (panel != Panel.FLIGHT) panel = Panel.MAP
    }
    fun pause() {
        if (panel == Panel.FLIGHT) return
        cancel()
        panel = Panel.PAUSE
        stopService(service)
    }
    fun resumePlay() {
        panel = Panel.MAP
        ensureWalking()
    }
    fun switchMode() {
        cancel()
        if (!input.available) { hint = "此设备仅支持触控"; return }
        touch = !touch
        prefs.set("touch",touch)
        hint = if (touch) "触控模式" else "体感模式"
    }
    fun toggleHand() {
        left = !left
        prefs.set("left",left)
    }

    fun showGrip() {
        cancel()
        panel = Panel.SAFETY
    }

    private fun begin() {
        val r = round ?: return
        if (r.stage != Stage.PLAY) return
        hint = ""
        power = 0.0
        trace = emptyList()
        series=0
        lastPractice=null
        if (touch) {
            panel = Panel.TOUCH
            meter = Meter(phase = Phase.AIM, x = -0.9, y = 0.35)
            return
        }
        panel = Panel.SENSOR
        meter = Meter()
        var tick = 0L
        input.start(SwingDetector(club==Club.PUTTER,left,continuous=practice)) { sample ->
            if (panel != Panel.SENSOR) return@start
            if (debug) trace = (trace + sample.rate.toFloat()).takeLast(160)
            if (sample.phase == Phase.AIM) {
                val offset = hypot(sample.x,sample.y).coerceAtMost(1.0)
                if (sample.ns - tick > 1e9*(0.28 + 0.52*offset) && sample.progress < 0.55) {
                    tick = sample.ns
                    if (prefs.enabled("sound")) Feedback.play(this,0,ToneGenerator.TONE_PROP_PROMPT)
                }
            }
            if (sample.phase == Phase.ARMED && meter.phase == Phase.AIM) Feedback.play(this)
            meter = sample
            if (sample.result != null) {
                val result = sample.result!!
                if (practice && result.valid) {
                    series++
                    lastPractice=SimulationCore.shoot(r,result,aim,false,club)
                    Feedback.play(this,22,ToneGenerator.TONE_PROP_BEEP2)
                    return@start
                }
                input.stop()
                if (practice && series>0) { endSeries(); return@start }
                if (!result.valid) {
                    // Keep a readable reason and a direct retry at the ball. Re-arming
                    // still requires an explicit tap, even on an interrupted attempt.
                    Feedback.play(this,18,ToneGenerator.TONE_PROP_NACK)
                } else score(result)
            }
        }
    }

    fun endSeries() {
        val r=round ?: return
        val last=lastPractice ?: return
        if (!practice || panel!=Panel.SENSOR) return
        input.stop()
        flight=Flight(r,last)
        committed=true
        panel=Panel.FLIGHT
    }

    fun moveRing(x: Double, y: Double) {
        if (panel != Panel.TOUCH || meter.phase != Phase.AIM) return
        meter = meter.copy(x = x.coerceIn(-1.45,1.45), y = y.coerceIn(-1.45,1.45))
        if (hypot(x,y) > 0.22) {
            timer?.cancel()
            meter = meter.copy(progress = 0.0)
        } else if (timer?.isActive != true) timer = lifecycleScope.launch {
            repeat(30) { delay(20); meter = meter.copy(progress = (it + 1)/30.0) }
            meter = Meter(Phase.ARMED)
            Feedback.play(this@MainActivity)
            delay(12000)
            this@MainActivity.cancel()
            hint = "已超时，请重新准备"
        }
    }

    fun pull(value: Double) {
        if (panel == Panel.TOUCH && meter.phase == Phase.ARMED) power = value.coerceIn(0.0,1.0)
    }

    fun release(accessible: Boolean = false) {
        if (panel != Panel.TOUCH || meter.phase != Phase.ARMED) return
        val p = if (accessible) club.reference
            else if (power < 0.045) return else power
        score(SwingResult(true,1.0,p))
    }

    private fun score(swing: SwingResult) {
        val r = round ?: return
        if (panel != Panel.TOUCH && panel != Panel.SENSOR) return
        timer?.cancel()
        val shot = SimulationCore.shoot(r,swing,aim,touch,club)
        Feedback.play(this, 42, ToneGenerator.TONE_PROP_BEEP2)
        flight = Flight(r,shot)
        panel = Panel.FLIGHT
        if (practice) {
            committed = true
            return
        }
        committed = false
        lifecycleScope.launch {
            round = store.change(r.id,r.shots) { it.settle(shot,System.currentTimeMillis()) }
            committed = true
        }
    }

    suspend fun landed() {
        while (!committed) delay(16)
        review = flight
        if (practice) {
            flight = null
            panel = Panel.REVIEW
            return
        }
        if (round?.stage == Stage.WON) Feedback.arrive(this)
        flight = null
        aim = 0.0
        panel = Panel.MAP
        ensureWalking()
    }
}
