package com.ghostaku.pocketgolf

import android.net.Uri
import android.content.Intent
import android.media.ToneGenerator
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import golf.*
import kotlinx.coroutines.*
import kotlin.math.hypot

enum class Panel { MAP, SAFETY, SENSOR, TOUCH, FLIGHT, PAUSE, BAG, GUIDE, REVIEW, WALLET }
data class Flight(val from: Round, val shot: Shot) {
    val path=shot.path
    val touchdown=if(shot.club==Club.PUTTER) 0 else (1..path.lastIndex).firstOrNull { path[it].z<=0 } ?: path.lastIndex
    val world=path.map { from.hole().world(it) }
    internal val direction by lazy(LazyThreadSafetyMode.NONE) { Direction(this) }
    val cup=from.hole().cup
    val closest=path.indices.minBy { (path[it]-cup).length() }
    val miss=(path[closest]-cup).length()
    val feature=shot.inCup || miss<.32
    val approach=if(feature) (closest downTo 0).firstOrNull { (path[it]-cup).length()>1.45 || path[it].z>.08 } ?: 0 else -1
    val contact=if(shot.cupIndex>=0) shot.cupIndex else closest
    val travelled=DoubleArray(path.size).apply {
        for(i in 1..path.lastIndex) this[i]=this[i-1]+(path[i]-path[i-1]).length()
    }
}

class MainActivity : ComponentActivity() {
    internal var bay:GodotBay?=null
        private set
    lateinit var cupAudio:CupAudio
        private set
    private val store by lazy { GolfDb.get(this) }
    private val input by lazy { SensorAdapter(this) }
    var wallet by mutableStateOf(StepWallet())
        private set
    internal var health by mutableStateOf(HealthState.CONNECT)
        private set
    var spending by mutableStateOf(false)
        private set
    private var syncJob:Job?=null
    private var denied=false
    fun showWallet() { panel=Panel.WALLET; syncHealth() }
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
    fun guide() { panel = Panel.GUIDE }
    // A single hole is a separate, transient round. Only positive ids belong to Room.
    private var official:Round?=null
    private var singleId=-1L
    val single get()=(round?.id ?: 0L)<0L
    private fun loadRound(value:Round) {
        cancel()
        practice=false
        review=null
        lastPractice=null
        series=0
        aim=0.0
        hint=""
        club=prefs.selected(value.id) ?: value.defaultClub()
        round=value
    }
    fun startSingle(index:Int) {
        if(index !in Bay.holes.indices || panel==Panel.FLIGHT) return
        loadRound(Round(--singleId,holeIndex=index))
    }
    fun resumeOfficial() { official?.let { loadRound(it) } }

    fun choose(value:Club) {
        val holeId=round?.id ?: return
        club = value
        if(!single) prefs.select(holeId,value)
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
    private var committed = false
    private val request = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { allowed ->
        denied=stepRead !in allowed
        if(denied) health=HealthState.DENIED else syncHealth()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        cupAudio=CupAudio(this)
        val light = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        touch = prefs.enabled("touch") || !input.available
        left = prefs.enabled("left")
        reduced = prefs.enabled("reduced")
        lifecycleScope.launch {
            store.walletFlow().collect { wallet=it ?: StepWallet() }
        }
        lifecycleScope.launch {
            store.change(-1,-1) { it }
            store.watch().collect { saved ->
                val next = saved?.round ?: return@collect
                official=next
                if(single) return@collect
                if (round?.id!=next.id) {
                    club=prefs.selected(next.id) ?: next.defaultClub()
                }
                round = next
            }
        }
        val supported=Build.FINGERPRINT!="robolectric" &&
            getSystemService(android.app.ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion>=0x30000
        if(supported && !intent.getBooleanExtra("nativeRenderer",false)) {
            try {
                val host=GodotBay(this)
                val root=host.mount()
                root.addView(androidx.compose.ui.platform.ComposeView(this).apply {
                    setContent { PocketGolf(this@MainActivity) }
                },-1,-1)
                setContentView(root)
                bay=host
            } catch(e:RuntimeException) {
                android.util.Log.w("PocketGolf","Godot initialization failed",e)
            } catch(e:LinkageError) {
                android.util.Log.w("PocketGolf","Godot unavailable",e)
            }
        }
        if(bay==null) setContent { PocketGolf(this) }
    }

    override fun onConfigurationChanged(newConfig:android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        bay?.configuration(newConfig)
    }

    override fun onStart() {
        super.onStart()
        bay?.start()
    }

    override fun onStop() {
        bay?.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        bay?.resume()
        active = true
        syncHealth()
    }

    override fun onDestroy() {
        cupAudio.close()
        input.stop()
        bay?.destroy()
        super.onDestroy()
    }

    override fun onPause() {
        active = false
        syncJob?.cancel()
        if (panel == Panel.SENSOR || panel == Panel.TOUCH) cancel()
        bay?.pause()
        super.onPause()
    }

    fun syncHealth() {
        if (!active || syncJob?.isActive==true) return
        syncJob=lifecycleScope.launch {
            health=HealthState.LOADING
            health=try {
                withContext(Dispatchers.IO) {
                    when(HealthConnectClient.getSdkStatus(this@MainActivity)) {
                        HealthConnectClient.SDK_AVAILABLE -> readToday(HealthConnectClient.getOrCreate(this@MainActivity),store)
                        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthState.INSTALL
                        else -> HealthState.UNAVAILABLE
                    }
                }.let { if (it==HealthState.CONNECT && denied) HealthState.DENIED else it }
            } catch(e:CancellationException) { throw e }
              catch(_:SecurityException) { HealthState.DENIED }
              catch(_:Exception) { HealthState.ERROR }
        }
    }

    fun healthSettings() {
        try { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }
        catch(_:RuntimeException) { health=HealthState.ERROR }
    }

    fun connect() {
        when(health) {
            HealthState.CONNECT -> try {
                request.launch(setOf(stepRead))
            } catch(_:RuntimeException) { health=HealthState.DENIED }
            HealthState.INSTALL -> {
                val pkg="com.google.android.apps.healthdata"
                try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=$pkg"))) }
                catch(_:RuntimeException) {
                    try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))) }
                    catch(_:RuntimeException) { health=HealthState.ERROR }
                }
            }
            HealthState.DENIED -> healthSettings()
            HealthState.UNAVAILABLE,HealthState.LOADING -> Unit
            else -> syncHealth()
        }
    }

    fun privacy() = startActivity(Intent(this,HealthPrivacyActivity::class.java))

    fun travel() {
        val r=round ?: return
        if (spending || r.stage!=Stage.WALK || panel!=Panel.MAP) return
        spending=true
        lifecycleScope.launch {
            try {
                val paid=store.spend(r.id,r.shots)
                if (paid && active) Feedback.arrive(this@MainActivity)
            } finally { spending=false }
        }
    }

    fun assist() {
        val r = round ?: return
        if (spending || r.stage != Stage.WALK) return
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
                Stage.ARRIVED, Stage.WON -> if(single) {
                    if(r.stage==Stage.WON) startSingle(r.holeIndex)
                    else round=r.copy(stage=Stage.PLAY)
                } else lifecycleScope.launch {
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
    }
    fun resumePlay() {
        panel = Panel.MAP
        syncHealth()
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
        if(single) {
            val next=r.settle(shot,System.currentTimeMillis())
            round=if(next.stage==Stage.WALK) next.copy(stage=Stage.ARRIVED) else next
            committed=true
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
        flight = null
        aim = 0.0
        panel = Panel.MAP
        if (round?.stage==Stage.WALK) syncHealth()
    }
}
