package com.ghostaku.pocketgolf

import android.content.Intent
import android.media.ToneGenerator
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import golf.*
import kotlinx.coroutines.*
import kotlin.math.hypot

enum class Panel { MAP, SAFETY, SENSOR, TOUCH, FLIGHT, PAUSE, BAG, GUIDE, REVIEW, WALLET, TRANSFER }
data class Flight(val from: Round, val shot: Shot) {
    val path=shot.path
    val touchdown=if(shot.club==Club.PUTTER) 0 else (1..path.lastIndex).firstOrNull { path[it].z<=0 } ?: path.lastIndex
    val world=path.map { from.hole().world(it) }
    val profileHeight=(world.maxOf { it.z }-minOf(world.first().z,world[touchdown].z)).coerceAtLeast(1.0)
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
    lateinit var cupAudio:CupAudio
        private set
    private val store by lazy { GolfDb.get(this) }
    private val input by lazy { SensorAdapter(this) }
    var wallet by mutableStateOf(StepWallet())
        private set
    internal val steps=StepSync(this) { store }
    internal val health get()=steps.state
    var spending by mutableStateOf(false)
        private set
    private var returnToRoute=false
    fun showWallet() {
        if(spending) return
        returnToRoute=panel==Panel.TRANSFER
        panel=Panel.WALLET
        syncHealth()
    }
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
    private var official:Save?=null
    private var gate:StrokeGate?=null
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
    fun resumeOfficial() { official?.let { loadRound(it.round) } }
    fun restartRound() {
        val expected=official ?: return
        if(single || panel!=Panel.PAUSE || spending) return
        lifecycleScope.launch {
            val save=store.restart(expected) ?: return@launch
            official=save
            loadRound(save.round)
        }
    }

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
    private var practiceFlight:Deferred<Flight>?=null
    private var active = false
    private var committed = false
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
            store.openRound()
            store.watch().collect { saved ->
                val next = saved?.round ?: return@collect
                official=saved
                if(single) return@collect
                if (round?.id!=next.id) {
                    club=prefs.selected(next.id) ?: next.defaultClub()
                }
                round = next
            }
        }
        setContent { PocketGolf(this) }
    }

    override fun onResume() {
        super.onResume()
        active = true
        steps.resume()
    }

    override fun onDestroy() {
        cupAudio.close()
        input.stop()
        super.onDestroy()
    }

    override fun onPause() {
        active = false
        steps.pause()
        if (panel == Panel.SENSOR || panel == Panel.TOUCH) cancel()
        super.onPause()
    }

    fun syncHealth()=steps.refresh()

    fun privacy() = startActivity(Intent(this,HealthPrivacyActivity::class.java))

    fun crossToTee(route:TeeWalk,assisted:Boolean) {
        val r=round ?: return
        if(panel!=Panel.TRANSFER || spending || r.teeWalk()!==route) return
        spending=true
        hint=""
        lifecycleScope.launch {
            try {
                val result=store.transfer(r.id,r.shots,route.steps,assisted)
                if(result==null) {
                    hint="未扣步，请确认余额后重试"
                    return@launch
                }
                official=result
                panel=Panel.MAP
                loadRound(result.round)
                if(active) Feedback.arrive(this@MainActivity)
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { hint="无法保存行程，请稍后重试" }
            finally { spending=false }
        }
    }

    fun travel()=arrive(false)
    fun assist()=arrive(true)
    private fun arrive(assisted:Boolean) {
        val r=round ?: return
        if (spending || r.stage!=Stage.WALK || panel!=Panel.MAP) return
        spending=true
        lifecycleScope.launch {
            try {
                val paid=store.spend(r.id,r.shots,assisted)
                if (paid && active) Feedback.arrive(this@MainActivity)
            } finally { spending=false }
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
                } else if(r.teeWalk()!=null) {
                    hint=""
                    panel=Panel.TRANSFER
                    syncHealth()
                } else lifecycleScope.launch {
                    store.advance(r.id,r.shots)
                    aim = 0.0
                    hint = ""
                }
            }
            else -> Unit
        }
    }

    fun cancel() {
        if(panel==Panel.FLIGHT || panel==Panel.TRANSFER && spending) return
        if(panel==Panel.WALLET && returnToRoute && round?.teeWalk()!=null) {
            returnToRoute=false
            panel=Panel.TRANSFER
            return
        }
        practiceFlight?.cancel()
        practiceFlight=null
        gate?.cancel()
        gate=null
        timer?.cancel()
        input.stop()
        power = 0.0
        panel = Panel.MAP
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
        gate?.cancel()
        gate=if(single || practice) null else official?.takeIf { it.round==r }?.let { StrokeGate(it) }
        if(gate==null && !single && !practice) return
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
        var count=0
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
                    val number=++count
                    practiceFlight?.cancel()
                    val pending=simulate(r,result,aim,false,club)
                    practiceFlight=pending
                    lifecycleScope.launch {
                        val latest=pending.await()
                        if(practiceFlight===pending) {
                            lastPractice=latest.shot
                            series=number
                        }
                    }
                    Feedback.play(this,22,ToneGenerator.TONE_PROP_BEEP2)
                    return@start
                }
                input.stop()
                if (practice && practiceFlight!=null) { endSeries(); return@start }
                if (!result.valid) {
                    // Keep a readable reason and a direct retry at the ball. Re-arming
                    // still requires an explicit tap, even on an interrupted attempt.
                    Feedback.play(this,18,ToneGenerator.TONE_PROP_NACK)
                } else score(result)
            }
        }
    }

    fun endSeries() {
        val pending=practiceFlight ?: return
        if (!practice || panel!=Panel.SENSOR) return
        input.stop()
        panel=Panel.FLIGHT
        committed=true
        lifecycleScope.launch {
            flight=pending.await()
            practiceFlight=null
        }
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

    // Snapshot all inputs before leaving the main thread. Physics, terrain
    // sampling and camera planning share the same immutable shot.
    private fun simulate(r:Round,swing:SwingResult,angle:Double,byTouch:Boolean,stick:Club) =
        lifecycleScope.async(Dispatchers.Default) {
            val shot=SimulationCore.shoot(r,swing,angle,byTouch,stick)
            ensureActive()
            Flight(r,shot).also { if(it.touchdown>=2) it.direction }
        }

    private fun score(swing: SwingResult) {
        val r = round ?: return
        if (!swing.valid || r.stage!=Stage.PLAY || (panel != Panel.TOUCH && panel != Panel.SENSOR)) return
        val rehearsal=practice
        val sandbox=single
        val receipt=if(rehearsal || sandbox) null else gate ?: return
        val angle=aim
        gate=null
        timer?.cancel()
        committed=false
        panel=Panel.FLIGHT
        val pending=simulate(r,swing,angle,touch,club)
        Feedback.play(this,42,ToneGenerator.TONE_PROP_BEEP2)
        lifecycleScope.launch {
            val replay=pending.await()
            val shot=replay.shot
            if(rehearsal || sandbox) {
                if(!rehearsal) {
                    val next=r.settle(shot,System.currentTimeMillis())
                    round=if(next.stage==Stage.WALK) next.copy(stage=Stage.ARRIVED) else next
                }
                committed=true
                flight=replay
                return@launch
            }
            val event=receipt?.confirm(shot,angle)
            if(event==null) {
                panel=Panel.MAP
                hint="本杆未确认，请从原球位重试"
                return@launch
            }
            flight=replay
            try {
                val save=store.record(event)
                official=save
                round=save.round
            } catch(e:CancellationException) { throw e }
              catch(_:ShotConflict) { hint="击球记录有冲突，已保留原成绩" }
              catch(_:Exception) { hint="本杆保存失败，请从原球位重试" }
            finally { committed=true }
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
