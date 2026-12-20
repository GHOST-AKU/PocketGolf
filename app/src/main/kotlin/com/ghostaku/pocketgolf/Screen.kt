package com.ghostaku.pocketgolf

import androidx.activity.compose.BackHandler
import androidx.core.graphics.withScale
import androidx.core.graphics.withSave
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import golf.*
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.*

private val Primary = Color(INK)
private val Accent = Color(BLUE)
private val Paper = Color(PAPER)
private val Muted = Color(0xff455049)
private fun fmt(pattern: String, vararg v: Any) = String.format(Locale.US,pattern,*v)

@Composable
private fun Label(text: String, size: Int = 15, tint: Color = Primary, spacing: Float = 0f,
                  weight: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier) {
    BasicText(text,modifier,style = TextStyle(color = tint, fontSize = size.sp, letterSpacing = spacing.sp,
        fontWeight = weight, fontFeatureSettings = "tnum", textAlign = TextAlign.Center, lineHeight = (size*1.28).sp))
}

@Composable
private fun Action(label: String, onClick: () -> Unit, tint: Color = Accent, size: Int = 15) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp,vertical = 8.dp),contentAlignment = Alignment.Center) {
        Label(label,size,tint)
    }
}

@Composable
private fun Readout(number: String, unit: String, size: Int) {
    Row(verticalAlignment = Alignment.Bottom) {
        Label(number,size,Primary,-size*.076f,FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Label(unit,if (unit == "m") 33 else 25,Primary,-1.2f,FontWeight.SemiBold,
            Modifier.padding(bottom = (size*.19f).dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxScope.Header(a: MainActivity) {
    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(start=23.dp,end=18.dp,top=6.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.height(48.dp).combinedClickable(onClick = {}, onLongClick = {
            if (BuildConfig.DEBUG) a.debug = !a.debug
        }),verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(25.dp)) {
                drawIntoCanvas {
                    val c = it.nativeCanvas
                    c.withScale(size.width/24,size.width/24) {
                        c.drawPath(path("M8 1 L24 6 L5 13Z"),paint(RED))
                        c.drawCircle(6f,18.7f,4.4f,paint(INK))
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Label("Pocket Golf",21,Primary,-1.1f,FontWeight.Bold)
        }
        if (a.panel != Panel.FLIGHT) {
            val close = a.panel != Panel.MAP
            Box(Modifier.size(48.dp).semantics { contentDescription = if (close) "取消" else "暂停" }
                .clickable(role=Role.Button) { if (close) a.cancel() else a.pause() },contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(40.dp).background(Color.White.copy(alpha=.7f),CircleShape)
                    .border(1.dp,Primary.copy(alpha=.10f),CircleShape)) {
                    val u = size.width/38
                    if (close) {
                        drawLine(Primary,Offset(14*u,14*u),Offset(24*u,24*u),2.2f*u)
                        drawLine(Primary,Offset(24*u,14*u),Offset(14*u,24*u),2.2f*u)
                    } else for (x in listOf(16f,22f))
                        drawLine(Primary,Offset(x*u,13*u),Offset(x*u,25*u),3.2f*u)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.CenterAt(y: Dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.align(Alignment.Center).offset(y=y), horizontalAlignment = Alignment.CenterHorizontally,content=content)
}

@Composable
private fun Settings(a: MainActivity) {
    var revision by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(Paper.copy(alpha=.97f)).systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(vertical=36.dp,horizontal=24.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Label("Pocket Golf",20,Primary,-.8f,FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Label("已暂停",34,weight=FontWeight.Bold)
        Action("继续",a::resumePlay,size=20)
        Spacer(Modifier.height(16.dp))
        if (a.round?.stage == Stage.PLAY) {
            Action(if (a.touch) "改用体感" else "改用触控",a::switchMode)
            Action(if (a.left) "左手 · 切换为右手" else "右手 · 切换为左手",a::toggleHand,Primary)
            if (!a.touch) Action("查看挥杆示范",a::showGrip,Primary)
        }
        key(revision) {
            for ((key,name) in listOf("sound" to "声音","haptic" to "振动","reduced" to "减弱动效")) {
                val on = a.prefs.enabled(key)
                Action(name + if (on) " · 开" else " · 关", {
                    a.prefs.set(key,!on)
                    if (key == "reduced") a.reduced = !on
                    revision++
                },Muted)
            }
        }
        Spacer(Modifier.height(16.dp))
        Label("站稳或坐稳，双手握牢手机\n只需舒适地小幅转动身体",14,Muted)
        Action("保存并退出",{ a.finish() },Primary)
    }
}

@Composable
private fun Safety(a: MainActivity) {
    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().verticalScroll(rememberScrollState())
        .padding(horizontal=24.dp,vertical=42.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.Center) {
        Label("体感   /   第一杆即生效",14,Accent)
        Spacer(Modifier.height(12.dp))
        Label("像握一支短杆",32,weight=FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        val demo = if (a.reduced) null else rememberInfiniteTransition(label="swing").animateFloat(
            initialValue=0f,targetValue=0f,animationSpec=infiniteRepeatable(keyframes {
                durationMillis = 3300
                0f at 350 using FastOutSlowInEasing
                0.78f at 1350 using FastOutSlowInEasing
                -0.65f at 1980 using FastOutSlowInEasing
                -0.65f at 2430 using FastOutSlowInEasing
                0f at 3200
            }),label="arc")
        Canvas(Modifier.fillMaxWidth().height(172.dp)) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.swingArc(size.width/2,size.height*0.51f,
                    min(size.width*0.43f,size.height*0.78f),demo?.value ?: 0.48f,a.left)
            }
        }
        Label("上杆     /     下挥过球     /     收杆",16,Primary,weight=FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Label("双手竖握，屏幕朝自己，下沿朝地。\n稳住等到轻震，沿弧线小幅抬起，\n轻轻下挥过起点，顺势收杆。",16,Muted)
        Spacer(Modifier.height(18.dp))
        Label("站稳或坐稳，确保周围空旷。\n不用甩腕或大力挥动，走路时请勿挥杆。",14,Muted)
        Spacer(Modifier.height(20.dp))
        Action("周围安全，开始击球",a::action,size=19)
        Action("使用触控",a::switchMode,Primary)
        Action("返回球场",a::cancel,Muted)
    }
}

@Composable
private fun BoxScope.ScoreLine(h: Dp, number: String, unit: String, title: String, subtitle: String) {
    val size = when { h < 680.dp -> 63; h < 760.dp -> 76; else -> 88 }
    val y = if (h < 720.dp) -h*0.328f else -h*0.342f
    Row(Modifier.align(Alignment.Center).offset(y=y).fillMaxWidth().padding(start=21.dp,end=24.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        Readout(number,unit,size)
        Column(horizontalAlignment=Alignment.End) {
            Label(title,16,Primary,-0.4f,FontWeight.Bold)
            Label(subtitle,14,Muted,0f,FontWeight.Medium)
        }
    }
}

@Composable
private fun BoxScope.FlightLabels(h: Dp, flight: Flight, progress: State<Float>) {
    val points = flight.shot.path
    val position = points[(points.lastIndex*progress.value).toInt().coerceIn(points.indices)]
    val distance = hypot(position.x-flight.from.x,position.y-flight.from.y)
    ScoreLine(h,fmt("%.1f",distance),"m",if (flight.from.putt()) "推杆" else "挖起杆","击球距离")
    CenterAt(h*0.35f) {
        Label(when {
            progress.value >= 1f -> if (flight.shot.inCup) "进洞" else "已落定"
            progress.value < 0.01f -> "击球"
            position.z > 0 -> "飞行中"
            else -> "滚动中"
        },20,Primary,-.5f,FontWeight.Bold)
        if (!flight.shot.touch) {
            val launch = flight.shot.launch
            val angle = Math.toDegrees(launch.offset)
            val line = when {
                abs(angle) < 0.05 -> "正向"
                angle < 0 -> fmt("左偏 %.1f°",-angle)
                else -> fmt("右偏 %.1f°",angle)
            }
            Label(fmt("虚拟初速 %.1f m/s   ·   起飞 %.0f°   ·   %s",
                launch.speed, Math.toDegrees(launch.elevation),line),13,Muted)
        }
    }
}

@Composable
private fun BoxScope.PlayLabels(a: MainActivity,r: Round,h: Dp,walk: Boolean) {
    val error by WalkService.error.collectAsState()
    val playing = !walk && a.panel == Panel.MAP
    val number = when {
        walk -> r.leg().remaining.toString()
        r.shots == 0 -> "30"
        else -> fmt("%.1f", r.distance())
    }
    ScoreLine(h,number,if (walk) "步" else "m",
        when { walk -> "距球位"; r.putt() -> "果岭"; else -> "HOLE 01" },
        if (walk) "剩余步数" else "PAR 3")
    if (playing) {
        HitTarget(h*0.238f,"白球，确认周围安全并准备",a::action)
        val message = when {
            a.hint.isNotBlank() -> a.hint
            a.aim != 0.0 -> fmt("瞄准  %+.1f°",Math.toDegrees(a.aim))
            else -> "轻触白球准备"
        }
        CenterAt(h*0.356f) {
            Label(message,20,Primary,-.5f,FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Label(if (a.touch) "触控模式   ·   左右滑动瞄准" else "确认周围安全   ·   左右滑动瞄准",13,Muted)
        }
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().fillMaxWidth().padding(horizontal=24.dp,vertical=12.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Canvas(Modifier.size(23.dp)) {
                    drawIntoCanvas {
                        val c = it.nativeCanvas
                        c.withScale(size.width/24,size.width/24) {
                            c.drawLine(21f,2f,11f,18f,paint(INK,1.8f))
                            c.drawPath(path("M2 16 Q3 14 6 15 L14 18 L12 22 L4 22 Q1 21 2 16Z"),paint(INK))
                        }
                    }
                }
                Spacer(Modifier.width(7.dp))
                Label(if (r.putt()) "推杆" else "挖起杆",14,Primary)
            }
            Label(fmt("第  %02d  杆",r.shots+1),14)
        }
    } else if (walk) {
        CenterAt(h*0.35f) {
            Label(error.ifEmpty { "收起手机，安心步行" },20,Primary,-.5f,FontWeight.Bold)
            Label(if (error.isEmpty()) "无需按现实方向行走" else "辅助移动不会增加步数",13,Muted)
        }
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=5.dp)) {
            if (error.isNotEmpty()) Action("重试计步",a::retryWalking)
            Action("辅助移动 · 不计步",a::assist,Muted,13)
        }
    }
}

@Composable
private fun BoxScope.HitTarget(y: Dp, name: String, action: () -> Unit) {
    Box(Modifier.align(Alignment.Center).offset(y=y).size(92.dp)
        .semantics { contentDescription = name }.clickable(role=Role.Button,onClick=action))
}

@Composable
private fun BoxScope.MotionLabels(a: MainActivity,h: Dp) {
    val m = a.meter
    val ready = m.phase in Phase.ARMED..Phase.VALID
    val rejected = m.phase == Phase.REJECTED
    val touch = a.panel == Panel.TOUCH
    val ink = Primary
    val title = when {
        rejected -> "再试一杆"
        m.phase == Phase.STILL -> "握稳手机"
        !ready -> "对准圆环"
        touch && a.power > 0 -> fmt("%.0f %%",a.power*100)
        touch -> "下拉后松开"
        m.phase == Phase.BACK -> "沿弧线下挥"
        m.phase == Phase.DOWN -> "挥过球位"
        m.phase != Phase.ARMED -> "顺势收杆"
        a.round?.putt() == true -> "轻轻推杆"
        else -> "小幅上杆"
    }
    Column(Modifier.align(Alignment.CenterStart).offset(y=-h*.305f).padding(horizontal=24.dp)) {
        Label(when {
            touch -> "触控"
            rejected -> "未计杆"
            else -> "体感"
        },15,if (ready) Primary else Accent,0f,FontWeight.Bold)
        Label(title,if (h < 760.dp) 38 else 44,ink,-1.8f,FontWeight.Bold)
    }
    if (rejected) HitTarget(0.dp,"重新准备",a::action)
    if (touch) HitTarget(0.dp, if (ready) "触控击球" else "自动对准",a::action)
    CenterAt(h*0.29f) {
        val help = when {
            rejected -> m.result?.errorReason.orEmpty()
            touch && !ready -> "拖动白球到中心，稳住片刻"
            touch && a.round?.putt() == true -> "轻拉至 80% 左右推杆"
            touch -> "向下拉满圆环，松手击球"
            m.phase == Phase.STILL -> "双手握稳，保持舒适姿势"
            !ready -> "保持握姿，等到轻震"
            a.round?.putt() == true -> "小幅后摆，向前推过球位"
            else -> "小幅抬起，下挥过球，顺势收杆"
        }
        Label(help,19,ink,-.4f,FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Label(if (rejected) "轻触白球重新准备" else if (touch) "也可点白球完成当前动作" else "保持站稳或坐稳，无需用力",13,ink.copy(alpha=.77f))
    }
    if (!touch) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
        Action("改用触控",a::switchMode,ink,14)
    }
}

@Composable
private fun BoxScope.Finish(a: MainActivity,r: Round,h: Dp) {
    val won = r.stage == Stage.WON
    Column(Modifier.align(Alignment.CenterStart).offset(y=-h*.273f).padding(horizontal=24.dp)) {
        Label(if (won) "HOLE 01    /    PAR 3" else "已到达球位",15,Primary,0f,FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Label(if (won) "进洞！" else "停稳后击球",if (won) 68 else 44,Primary,-2f,FontWeight.Bold)
    }
    HitTarget(0.dp,if (won) "再来一洞" else "返回球位",a::action)
    CenterAt(h*0.205f) {
        if (won) {
            val seconds = ((r.finish-r.since)/1000).coerceAtLeast(0)
            Label(fmt("%d 杆     %d 步     %02d:%02d",r.shots,r.steps,seconds/60,seconds%60),23,Primary,-.6f,FontWeight.Bold)
            if (r.assisted || r.touched) Label(listOfNotNull(if (r.touched) "触控击球" else null,
                if (r.assisted) "辅助移动不计步" else null).joinToString("  ·  "),13,Primary)
        }
        Action(if (won) "轻触白球再来一洞" else "轻触白球查看下一杆",a::action,Primary)
    }
}

@Composable
private fun BoxScope.Diagnostics(a: MainActivity,r: Round) {
    Column(Modifier.align(Alignment.CenterStart).background(Paper.copy(alpha=.92f)).padding(10.dp)) {
        val m = a.meter
        Label(fmt("%s  %.1f Hz  %.2f rad/s",m.phase,m.hz,m.rate),12,Accent)
        Label("t = ${m.ns} ns · ${r.source.ifEmpty { "—" }} · ${r.credit}/${r.leg().required}",11)
        Canvas(Modifier.size(205.dp,64.dp)) {
            val points = a.trace
            for (i in 1 until points.size) {
                fun p(k: Int) = Offset(k*size.width/160,size.height*(1-points[k]/5.5f))
                drawLine(Accent,p(i-1),p(i),1.5.dp.toPx())
            }
        }
        if (a.hint.isNotEmpty()) Label(a.hint,12)
    }
}

@Composable
fun PocketGolf(a: MainActivity) {
    val r = a.round ?: return
    val terrain = remember { Terrain.render() }
    val mode = a.panel
    val motion = mode == Panel.TOUCH || mode == Panel.SENSOR
    val flight = a.flight
    val current = flight?.from ?: r
    var finalShot by remember(r.id) { mutableStateOf<Flight?>(null) }
    val walk = current.stage == Stage.WALK
    val done = current.stage == Stage.ARRIVED || current.stage == Stage.WON
    val armed = motion && a.meter.phase in Phase.ARMED..Phase.VALID
    val t = remember(flight) { Animatable(0f) }
    LaunchedEffect(flight) {
        if (flight != null) {
            if (flight.shot.inCup) finalShot = flight
            val duration = if (flight.shot.touch) 1760 else flight.shot.playbackMillis
            t.animateTo(1f,tween(if (a.reduced) 80 else duration,
                delayMillis = if (a.reduced) 0 else 260, easing=LinearEasing))
            delay(if (a.reduced) 0 else 280)
            a.landed()
        }
    }
    val reveal = animateFloatAsState(if (motion) 1f else 0f,tween(if (a.reduced) 0 else 370),label="lens")
    val green = animateFloatAsState(if (armed) 1f else 0f,tween(if (a.reduced) 0 else 300),label="lock")
    val arrival = animateFloatAsState(if (done) 1f else 0f,tween(if (a.reduced) 0 else 530),label="arrive")
    val close = animateFloatAsState(if (current.stage == Stage.PLAY) 1f else 0f,tween(if (a.reduced) 0 else 650),label="green")
    val progress = animateFloatAsState(if (done) 1f else current.credit.toFloat()/current.leg().required.coerceAtLeast(1),
        tween(if (a.reduced) 0 else 320),label="walk")
    val pulse = if (!a.reduced && !done && mode != Panel.PAUSE && mode != Panel.SAFETY)
        rememberInfiniteTransition(label="pulse").animateFloat(0f,1f,
            infiniteRepeatable(tween(2200,easing=LinearEasing)),label="halo") else remember { mutableFloatStateOf(0f) }
    BackHandler {
        when (mode) {
            Panel.PAUSE -> a.resumePlay()
            Panel.MAP -> a.pause()
            else -> a.cancel()
        }
    }
    val target = a.meter.phase
    val dragInput = Modifier.pointerInput(mode,r.stage,target) {
            var drag = 0f
            detectDragGestures(onDragStart = { drag=0f },
                onDragEnd = { if (mode == Panel.TOUCH && target == Phase.ARMED) a.release() },
                onDragCancel = { a.pull(0.0) }) { change, amount ->
                change.consume()
                if (mode == Panel.MAP && r.stage == Stage.PLAY) {
                    a.aim = (a.aim + amount.x/size.width*0.9).coerceIn(-0.36,0.36)
                    a.hint = ""
                } else if (mode == Panel.TOUCH) {
                    if (target == Phase.AIM) {
                        val unit = min(size.width*.35,size.height*.17)*.62
                        a.moveRing((change.position.x-size.width/2)/unit,(change.position.y-size.height/2)/unit)
                    } else {
                        drag += amount.y
                        a.pull(drag / (size.height*.17))
                    }
                }
            }
        }
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper).then(dragInput)) {
        val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                val scale=min(size.width/390,size.height/720)
                val w=size.width/scale
                val height=size.height/scale
                c.withScale(scale,scale) {
                    val lens = reveal.value
                    val win = current.stage == Stage.WON
                    if (win) {
                        if (arrival.value < 1f) finalShot?.let {
                            c.course(terrain,w,height,it.from,0f,pulse.value,it,1f,1f,0f,0f)
                        }
                        c.drawCircle(w/2,height*0.324f,height*arrival.value,paint(LOCK))
                    } else if (lens < 1f && (!done || arrival.value < 1f)) {
                        c.course(terrain,w,height,current,Math.toDegrees(a.aim).toFloat(),pulse.value,
                            flight,t.value,close.value,progress.value,arrival.value)
                    }
                    if (lens > 0f && !done) {
                        // Grow the dial out of the tee. On impact it shrinks back into the ball.
                        c.withSave {
                            val cy = height*(0.738f - 0.238f*lens)
                            c.clipPath(android.graphics.Path().apply {
                                addCircle(w/2,cy,height*0.75f*lens,android.graphics.Path.Direction.CW)
                            })
                            c.translate(0f,cy-height/2)
                            c.instrument(w,height,a.meter,a.power.toFloat(),pulse.value,green.value,mode == Panel.SENSOR,a.left)
                        }
                    }
                    if (done) {
                        if (arrival.value >= 1f) c.drawColor(LOCK.toInt())
                        val pop = arrival.value
                        c.drawCircle(w/2,height/2,69f*pop,paint(0x89ffffff,1f))
                        c.drawCircle(w/2,height/2,81f*pop,paint(0x45ffffff,1f))
                        c.ball(w/2,height/2,42f*pop)
                    }
                }
            }
        }
        Header(a)
        when {
            motion -> MotionLabels(a,h)
            done -> if (arrival.value > 0.79f) Finish(a,r,h)
            flight != null -> FlightLabels(h,flight,t.asState())
            else -> PlayLabels(a,current,h,walk)
        }
        if (a.debug && BuildConfig.DEBUG) Diagnostics(a,r)
        if (mode == Panel.SAFETY) Safety(a)
        if (mode == Panel.PAUSE) Settings(a)
    }
}
