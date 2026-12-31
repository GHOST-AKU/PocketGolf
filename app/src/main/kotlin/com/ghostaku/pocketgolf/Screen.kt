package com.ghostaku.pocketgolf

import androidx.activity.compose.BackHandler
import androidx.core.graphics.withScale
import androidx.core.graphics.withSave
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateRotation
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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.math.*

internal val Primary = Color(INK)
internal val Accent = Color(BLUE)
internal val Paper = Color(PAPER)
internal val Muted = Color(0xff455049)
internal fun fmt(pattern: String, vararg v: Any) = String.format(Locale.US,pattern,*v)

@Composable
internal fun Label(text: String, size: Int = 15, tint: Color = Primary, spacing: Float = 0f,
                  weight: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier) {
    BasicText(text,modifier,style = TextStyle(color = tint, fontSize = size.sp, letterSpacing = spacing.sp,
        fontWeight = weight, fontFeatureSettings = "tnum", textAlign = TextAlign.Center, lineHeight = (size*1.28).sp))
}

@Composable
internal fun Action(label: String, onClick: () -> Unit, tint: Color = Accent, size: Int = 15) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp,vertical = 8.dp),contentAlignment = Alignment.Center) {
        Label(label,size,tint)
    }
}

@Composable
internal fun Readout(number: String, unit: String, size: Int) {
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
        Row(Modifier.height(48.dp).combinedClickable(onClick = { if (a.panel==Panel.MAP) a.guide() }, onLongClick = {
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
            Label(if (a.panel==Panel.MAP && a.single) "单洞  ⌄" else if (a.panel==Panel.MAP) "潮汐湾  ⌄" else "Pocket Golf",21,Primary,-.8f,FontWeight.Bold)
        }
        if(a.panel==Panel.MAP && a.single) {
            Action("回正式局",a::resumeOfficial,Accent,14)
        } else if(a.panel==Panel.MAP) {
            Row(Modifier.weight(1f).padding(end=6.dp).height(44.dp).clickable { a.showWallet() },
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.End) {
                Label(if(a.wallet.syncedMs==0L) "健康步数  ›" else fmt("%,d 步  ›",a.wallet.available),
                    15,Accent,weight=FontWeight.Bold)
            }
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
    var confirmRestart by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Paper.copy(alpha=.97f)).systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(vertical=36.dp,horizontal=24.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Label("Pocket Golf",20,Primary,-.8f,FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Label("已暂停",34,weight=FontWeight.Bold)
        Action("继续",a::resumePlay,size=20)
        Spacer(Modifier.height(16.dp))
        if (a.round?.stage == Stage.PLAY) {
            Action("全场地图",a::guide,Primary)
            Action(if (a.practice) "结束试挥" else "原地试挥 · 不计杆",{ a.rehearse(!a.practice) },Primary)
            Action(if (a.touch) "改用体感" else "改用触控",a::switchMode)
            Action(if (a.left) "左手 · 切换为右手" else "右手 · 切换为左手",a::toggleHand,Primary)
            Action("查看挥杆示范",a::showGrip,Primary)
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
        if(a.single) {
            Action("重打本洞",{a.startSingle(a.round!!.holeIndex)})
            Action("回正式局",a::resumeOfficial,Primary)
        } else {
            Action("保存并退出",{ a.finish() },Primary)
            if(confirmRestart) {
                Label("结束当前正式局，从第 1 洞重开。步数余额保留。",14,Muted)
                Row {
                    Action("取消",{ confirmRestart=false },Primary)
                    Action("确认重开",a::restartRound,Accent)
                }
            } else Action("重新开局",{ confirmRestart=true },Muted,14)
        }
    }
}

@Composable
private fun BoxScope.ScoreLine(h: Dp, number: String, unit: String, title: String, subtitle: String, elevation:String?=null) {
    // Let the insets and the width of the digits set the baseline. The
    // distance and the hole facts share the band above the curved map.
    BoxWithConstraints(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(h*.242f)
        .statusBarsPadding().padding(top=54.dp,start=20.dp,end=20.dp)) {
        val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
        val digits=number.sumOf { if(it=='.') .26 else .55 }.toFloat().coerceAtLeast(1.5f)
        val room=(maxWidth.value-149f*fontScale).coerceAtLeast(72f)
        val size=min(min(maxHeight.value*.84f,room/digits)/fontScale,90f).toInt().coerceAtLeast(26)
        val showGrade=maxHeight>=57.dp
        Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            Readout(number,unit,size)
            Column(horizontalAlignment=Alignment.End) {
                Label(title,16,Primary,-.4f,FontWeight.Bold)
                Label(subtitle,14,Muted,weight=FontWeight.Medium)
                if(elevation!=null && showGrade) Label(elevation,13,Accent)
            }
        }
    }
}

@Composable
private fun BoxScope.FlightLabels(h: Dp, flight: Flight, progress: State<Float>) {
    val points = flight.shot.path
    // The camera moves on every display frame. Re-layout the distance text
    // only when its 50 ms time slice changes, including the final frame.
    val frame by remember(flight,progress) { derivedStateOf {
        val i=(points.lastIndex*progress.value).toInt().coerceIn(points.indices)
        if(i==points.lastIndex) i else i/6*6
    } }
    val position=points[frame]
    val notice=max(96,points.lastIndex*1100/flight.shot.playbackMillis)
    val impact=flight.shot.impacts.lastOrNull { frame-it.index in 0..notice }
    val distance = hypot(position.x-flight.from.x,position.y-flight.from.y)
    ScoreLine(h,fmt("%.1f",distance),"m",flight.shot.club.label,"击球距离",
        if(position.z>.1) fmt("离地 %.1f m",position.z) else null)
    CenterAt(h*0.35f) {
        Label(when {
            frame==points.lastIndex && flight.shot.inCup -> "进洞！"
            frame==points.lastIndex && flight.shot.cupResult==CupResult.LIP_OUT -> "擦过洞沿"
            frame==points.lastIndex && flight.feature && (flight.cup-points.last()).length()<1 -> fmt("距洞 %.0f 厘米",(flight.cup-points.last()).length()*100)
            frame==points.lastIndex && flight.feature -> "错过洞口"
            frame==points.lastIndex -> flight.shot.lie.label
            impact!=null -> impact.message()
            flight.shot.cupResult==CupResult.RIM && frame>=flight.contact -> "绕杯中"
            flight.feature && frame>flight.approach -> "洞口特写"
            frame==0 -> "击球"
            position.z > 0 -> "飞行中"
            else -> "滚动中"
        },20,Primary,-.5f,FontWeight.Bold)
        run {
            val launch = flight.shot.launch
            val angle = Math.toDegrees(launch.offset)
            val line = when {
                abs(angle) < 0.05 -> "正向"
                angle < 0 -> fmt("左偏 %.1f°",-angle)
                else -> fmt("右偏 %.1f°",angle)
            }
            if(impact!=null) Label(fmt("碰撞前后   %.1f → %.1f m/s",impact.incomingSpeed,impact.outgoingSpeed),
                14,Accent,weight=FontWeight.Bold)
            else Label(fmt("虚拟初速 %.1f m/s   ·   起飞 %.0f°   ·   %s",
                launch.speed, Math.toDegrees(launch.elevation),line),13,Muted)
        }
    }
}

@Composable
private fun BoxScope.PlayLabels(a: MainActivity,r: Round,h: Dp,walk: Boolean,forecast: Shot?,angled:Boolean,price:Int) {
    val available=a.wallet.available
    val playing = !walk && a.panel == Panel.MAP
    val number = when {
        walk -> price.toString()
        r.distance()<1 -> fmt("%.0f",r.distance()*100)
        r.shots == 0 || r.distance()>=100 -> r.distance().roundToInt().toString()
        else -> fmt("%.1f", r.distance())
    }
    ScoreLine(h,number,if (walk) "步" else if (r.distance()<1) "cm" else "m",
        if (walk) "距球位" else fmt("%02d  %s",r.holeIndex+1,if(r.shots==0) r.hole().name else r.lie().label),
        if (walk) "剩余步数" else "PAR ${r.hole().par}  ·  第 ${r.shots+1} 杆",
        if(playing && !r.putt()) elevationLabel(r.hole(),r.pos()) else null)
    if (playing) {
        HitTarget(h*0.238f,"白球，确认周围安全并准备",a::action)
        val suggested=Club.recommend(r)
        val offer=suggested!=a.club && !a.practice && a.aim==0.0 && r.penalty.isEmpty()
        val message = when {
            a.hint.isNotBlank() -> a.hint
            a.practice && !a.touch -> "点白球连续试挥  ·  不计杆"
            a.practice -> "点白球试挥  ·  不计杆"
            offer && suggested==Club.PUTTER -> "当前${a.club.label}   ·   换推杆  ›"
            offer -> "建议换${suggested.label}  ›"
            r.penalty.isNotEmpty() && a.aim==0.0 -> r.penalty+"罚 1 杆，原位重打"
            forecast!=null && forecast.impacts.isNotEmpty() ->
                forecast.impacts.first().warning()
            forecast?.lie?.penalty==true -> "预计${forecast.lie.label}  ·  滑动调整"
            a.aim != 0.0 -> fmt("瞄准  %s %.1f°",if(a.aim<0) "左" else "右",abs(Math.toDegrees(a.aim)))
            a.club==Club.PUTTER && a.touch -> "点白球准备  ·  下拉控制推距"
            a.club==Club.PUTTER -> "点白球轻推  ·  小幅后摆"
            else -> "轻触白球准备"
        }
        val compact=h*.20f-WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()<112.dp
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
            .padding(horizontal=17.dp,vertical=if(compact) 0.dp else 4.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            if (offer && a.hint.isBlank()) Label(message,if(compact) 16 else 19,Accent,weight=FontWeight.Bold,modifier=Modifier.clickable { a.choose(suggested) })
            else Label(message,if(compact) 16 else 19,if (forecast?.lie?.penalty==true || !forecast?.impacts.isNullOrEmpty()) Color(0xffb52e13) else Primary,-.5f,FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            val preview = forecast?.let { fmt("%.0f%% · %.1f m · %s",a.club.reference*100,it.distance(),it.lie.label) }.orEmpty()
            Label(if(angled) "横拖旋转  ·  双指缩放  ·  拖动白球瞄准"
                else if (r.shots==0 && a.aim==0.0 && r.holeIndex==0 && !a.practice)
                (if (a.touch) "触控" else "体感")+"   ·   左右滑动瞄准   ·   点球杆选杆"
                else "${direction(r)}    /    $preview",13,Muted)
            Spacer(Modifier.height(if(compact) 0.dp else if(h>780.dp) 14.dp else 4.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Primary.copy(alpha=.09f)))
            Row(Modifier.fillMaxWidth().height(if(compact) 44.dp else 52.dp),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.height(44.dp).clickable { a.bag() },verticalAlignment=Alignment.CenterVertically) {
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
                    Label(a.club.label+"  ⌃",15,Accent,weight=FontWeight.Bold)
                }
                Action("挥杆教学",a::showGrip,Primary,14)
                Box(Modifier.background(if(a.practice) Accent else Color(0xffe4ebff),CircleShape)
                    .clickable(role=Role.Button) { a.rehearse(!a.practice) }.padding(14.dp,10.dp)) {
                    Label(if(a.practice) "结束试挥" else "试挥",14,if(a.practice) Color.White else Accent,
                        weight=FontWeight.Bold)
                }
            }
        }
    } else if (walk) {
        val enough=price<=available
        val ready=a.health==HealthState.READY || a.health==HealthState.ZERO || a.health==HealthState.BASELINE
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
            .padding(horizontal=10.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Label(when {
                enough -> fmt("可用 %,d 步    /    抵达后剩 %,d 步",available,available-price)
                ready -> fmt("可用 %,d 步    ·    还差 %,d 步",available,price-available)
                else -> "用今天走过的步数前往球位"
            },17,Primary,-.4f,FontWeight.Bold)
            Label(if (enough) "按球道路线扣步  ·  每步 0.65 米"
                else if(ready) "可以关闭游戏，走够后再回来" else "点右上角查看健康连接和余额",13,Muted)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(enough) Action(if(a.spending) "前往球位…" else "用 $price 步前往  →",a::travel,Accent,17)
                else if (ready) Action("刷新步数",a::syncHealth)
                else Action("查看步数",a::showWallet)
                Action("辅助移动 · 不计步",a::assist,Muted,13)
            }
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
    val phase by remember(a) { derivedStateOf { a.meter.phase } }
    val ready = phase in Phase.ARMED..Phase.VALID
    val rejected = phase == Phase.REJECTED
    val touch = a.panel == Panel.TOUCH
    val ink = Primary
    val rolling=touch && ready && a.club==Club.PUTTER
    val sample=if(rolling) forecast(a.round!!,Club.PUTTER) {
        a.aim to (if(a.power>0) a.power else Club.PUTTER.reference)
    } else null
    val title = when {
        a.practice && !touch && a.series>0 -> fmt("%.1f m",a.lastPractice!!.distance())
        rejected -> "再试一杆"
        phase == Phase.STILL -> "握稳手机"
        !ready -> "对准圆环"
        sample!=null && a.power>0 -> fmt("约 %.2f m",sample.distance())
        touch && a.power > 0 -> fmt("%.0f %%",a.power*100)
        touch -> "下拉后松开"
        phase == Phase.BACK -> "沿弧线下挥"
        phase == Phase.DOWN -> "挥过球位"
        phase != Phase.ARMED -> "顺势收杆"
        a.club==Club.PUTTER -> "轻轻推杆"
        else -> "转肩上杆"
    }
    Column(Modifier.align(Alignment.CenterStart).offset(y=-h*.305f).padding(horizontal=24.dp)) {
        Label(when {
            touch -> "触控"
            a.practice && a.series>0 -> "第 ${a.series} 次"
            rejected -> "未计杆"
            else -> "体感"
        }+"   /   "+a.club.label+(if (a.practice) "  ·  试挥" else ""),15,if (ready) Primary else Accent,0f,FontWeight.Bold)
        Label(title,if (h < 760.dp) 38 else 44,ink,-1.8f,FontWeight.Bold)
    }
    if (rejected) HitTarget(0.dp,"重新准备",a::action)
    if (touch) HitTarget(0.dp, if (ready) "触控击球" else "自动对准",a::action)
    CenterAt(h*0.29f) {
        val help = when {
            a.practice && !touch && a.series>0 -> "继续来回挥杆，或回看上一球"
            rejected -> a.meter.result?.errorReason.orEmpty()
            touch && !ready -> "拖动白球到中心，稳住片刻"
            sample!=null && a.power>0 -> when {
                sample.inCup -> "球路对准  ·  松开轻推"
                sample.distance()>a.round!!.distance() -> "可能推过  ·  往回收一点"
                else -> fmt("距洞 %.2f m  ·  下拉调整",a.round!!.distance())
            }
            sample!=null -> fmt("距洞 %.2f m  ·  下拉调推距",a.round!!.distance())
            touch -> fmt("下拉调力度  ·  点球固定 %.0f%%",a.club.reference*100)
            phase == Phase.STILL -> "双手握稳，保持舒适姿势"
            !ready -> "保持握姿，等到轻震"
            a.club==Club.PUTTER -> "小幅后摆，向前推过球位"
            else -> if(a.left) "向左转肩，向右挥过球位" else "向右转肩，向左挥过球位"
        }
        Label(help,19,ink,-.4f,FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Label(if (rejected) "轻触白球重新准备" else if(sample!=null) fmt("点按固定 51%%   /   下拉 %.0f%%",a.power*100)
            else if (touch) "也可点白球完成当前动作" else if (ready) "连贯挥完，听击球声" else "握姿不限，停稳后自动记录起点",13,ink.copy(alpha=.77f))
    }
    if (!touch) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
        Row {
            if (a.practice && a.series>0) Action("结束并回放",a::endSeries,ink,17)
            if(rejected) Action("看动作分解",a::showGrip)
            Action("改用触控",a::switchMode,ink,14)
        }
    }
}

@Composable
private fun BoxScope.Finish(a: MainActivity,r: Round,h: Dp) {
    val won = r.stage == Stage.WON
    Column(Modifier.align(Alignment.CenterStart).offset(y=-h*.273f).padding(horizontal=24.dp)) {
        Label(if (won) fmt("%02d  %s    /    PAR %d",r.holeIndex+1,r.hole().name,r.hole().par) else "第 ${r.holeIndex+1} 洞  /  ${r.lie().label}",15,Primary,0f,FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        if(!won) Label("已到球位",44,Primary,-2f,FontWeight.Bold)
    }
    if(won) WinTitle(a,r,h,a.review?.takeIf { it.from.id==r.id })
    val last = r.holeIndex==Bay.holes.lastIndex
    val next = when {
        !won -> "查看下一杆"
        a.single -> "重打本洞"
        last -> "再打 18 洞"
        else -> "查看转场路线  ·  ${r.teeWalk()?.steps} 步  ›"
    }
    HitTarget(0.dp,next,a::action)
    CenterAt(h*(if(won) .264f else .205f)) {
        if(a.single) {
            Label("单洞练习   /   第 ${r.holeIndex+1} 洞   ·   ${r.shots} 杆",17,weight=FontWeight.Bold)
            Action("选择其他球洞  ↗",a::guide,Primary,17)
        } else if (won) {
            val seconds = ((r.finish-r.since)/1000).coerceAtLeast(0)
            Label(fmt("%d 杆     %d 步     %02d:%02d",r.shots,r.steps,seconds/60,seconds%60),23,Primary,-.6f,FontWeight.Bold)
            val total = r.scores().sum()
            val par = Bay.holes.take(r.holeIndex+1).sumOf { it.par }
            Label(fmt("累计 %d 杆  (%+d)   ·   %d 步",total,total-par,r.previousSteps+r.steps),15)
            if (last) Label("前九  ${r.scores().take(9).sum()} 杆    /    后九  ${r.scores().drop(9).sum()} 杆",15,weight=FontWeight.Bold)
            else if (r.holeIndex==8) Label("前九洞完成  ·  标准杆 36",15,weight=FontWeight.Bold)
            if (r.penalties>0) Label("本洞含 ${r.penalties} 杆罚杆",13)
            if (r.previousAid && !r.touched && !r.assisted) Label("此前球洞使用过辅助",13)
            if (r.assisted || r.touched) Label(listOfNotNull(if (r.touched) "触控击球" else null,
                if (r.assisted) "辅助移动不计步" else null).joinToString("  ·  "),13,Primary)
        }
        if (!won && !a.single) Label(fmt("步数余额  %,d",a.wallet.available),16,weight=FontWeight.Bold)
        Action(next,a::action,Primary,18)
    }
}

@Composable
private fun BoxScope.Diagnostics(a: MainActivity,r: Round,required:Int) {
    Column(Modifier.align(Alignment.CenterStart).background(Paper.copy(alpha=.92f)).padding(10.dp)) {
        val m = a.meter
        Label(fmt("%s  %.1f Hz  %.2f rad/s",m.phase,m.hz,m.rate),12,Accent)
        Label("t = ${m.ns} ns · ${r.source.ifEmpty { "—" }} · ${r.credit}/$required",11)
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

// Keep one running prediction and the most recent input. Cancelling a
// coroutine for every touch event still leaves its CPU work running.
@Composable
internal fun forecast(r:Round,club:Club,input:()->Pair<Double,Double>):Shot? {
    val latest by rememberUpdatedState(input)
    val result=remember(r,club) { mutableStateOf<Shot?>(null,referentialEqualityPolicy()) }
    LaunchedEffect(r,club) {
        snapshotFlow { latest() }.conflate().collect { (aim,power) ->
            result.value=withContext(Dispatchers.Default) {
                SimulationCore.shoot(r,SwingResult(true,1.0,power),aim,true,club)
            }
        }
    }
    return result.value
}

@Composable
private fun pulseFor(mode:Panel,r:Round,reduced:Boolean):State<Float> {
    // Two sweeps draw attention to the next action. Once settled, staying on
    // a map should not schedule any frames. The input dial stays responsive.
    val value=remember(mode,r.id,r.shots,r.stage,reduced) { Animatable(0f) }
    LaunchedEffect(value) {
        if(reduced) return@LaunchedEffect
        when(mode) {
            Panel.MAP -> if(r.stage==Stage.PLAY || r.stage==Stage.WALK) {
                repeat(2) {
                    value.snapTo(0f)
                    value.animateTo(1f,tween(2200,easing=LinearEasing))
                }
            }
            Panel.TOUCH -> while(isActive) {
                value.animateTo(1f,tween(2200,easing=LinearEasing))
                value.snapTo(0f)
            }
            else -> Unit
        }
    }
    return value.asState()
}

@Composable
internal fun preparedTerrain(hole:Hole):Terrain? {
    val plan=remember(hole.site) { mutableStateOf<Terrain?>(null) }
    LaunchedEffect(hole.site) {
        plan.value=withContext(Dispatchers.Default) { Terrain.plan(hole) }
    }
    return plan.value
}

@Composable
fun PocketGolf(a: MainActivity) {
    val r = a.round ?: return
    val terrain = preparedTerrain(r.hole())
    val mode = a.panel
    val motion = mode == Panel.TOUCH || mode == Panel.SENSOR
    val flight = a.flight
    val current = flight?.from ?: r
    var finalShot by remember(r.id) { mutableStateOf<Flight?>(null) }
    val walk = current.stage == Stage.WALK
    val done = current.stage == Stage.ARRIVED || current.stage == Stage.WON
    val club=a.club
    val forecast=if(mode==Panel.MAP && current.stage==Stage.PLAY)
        forecast(current,club) { a.aim to club.reference } else null
    // Use the settled round to plan the walk during replay, before the HUD
    // needs its price. A missing route must never appear as a free walk.
    val routeState=remember(r.id,r.shots) { mutableStateOf<List<V>?>(null) }
    val needsRoute=r.stage==Stage.WALK || r.stage==Stage.ARRIVED
    LaunchedEffect(r.id,r.shots,needsRoute) {
        if(needsRoute) routeState.value=withContext(Dispatchers.Default) { r.route() }
    }
    val route=routeState.value.orEmpty()
    var angled by remember(current.id,current.shots) { mutableStateOf(false) }
    var camera by remember { mutableStateOf(a.prefs.camera()) }
    val change=remember(current.id,current.shots) { CameraChange() }
    var cut by remember(change) { mutableIntStateOf(0) }
    val transition=remember(change,cut) { Animatable(if(cut==0 || a.reduced) 1f else 0f) }
    LaunchedEffect(transition) {
        if(transition.value<1f) transition.animateTo(1f,tween(380,easing=FastOutSlowInEasing))
    }
    fun selectCamera(next:CameraMode) {
        if(next!=camera && (angled || flight!=null) && !a.reduced) {
            change.begin()
            cut++
        }
        camera=next
        a.prefs.camera(next)
    }
    fun setAngle(on:Boolean) {
        if(on && camera==CameraMode.TOP) selectCamera(CameraMode.AUTO)
        angled=on
    }
    var orbit by remember(current.id,current.shots) { mutableStateOf(Orbit()) }
    val target by remember(a) { derivedStateOf { a.meter.phase } }
    val armed = motion && target in Phase.ARMED..Phase.VALID
    val t = remember(flight) { Animatable(0f) }
    LaunchedEffect(flight) {
        if (flight != null) {
            if (flight.shot.inCup) finalShot = flight
            flight.replay(a,t)
            a.landed()
        }
    }
    val reveal = animateFloatAsState(if (motion) 1f else 0f,tween(if (a.reduced) 0 else 370),label="lens")
    val green = animateFloatAsState(if (armed) 1f else 0f,tween(if (a.reduced) 0 else 300),label="lock")
    val arrival = animateFloatAsState(if (done) 1f else 0f,tween(if (a.reduced) 0 else 530,delayMillis=if(!a.reduced && current.stage==Stage.ARRIVED) 1060 else 0),label="arrive")
    val required = remember(route) { WalkLeg((1 until route.size).sumOf { (route[it]-route[it-1]).length() }).required }
    val progress = animateFloatAsState(if (done) 1f else if (walk) current.credit.toFloat()/required.coerceAtLeast(1) else 0f,
        tween(if (a.reduced) 0 else 1020),label="walk")
    val pulse=pulseFor(mode,current,a.reduced)
    BackHandler {
        when (mode) {
            Panel.PAUSE -> a.resumePlay()
            Panel.MAP -> a.pause()
            else -> a.cancel()
        }
    }
    val dragInput = Modifier.pointerInput(mode,r.stage,target,angled) {
            if(mode!=Panel.MAP && mode!=Panel.TOUCH) return@pointerInput
            if(angled && mode==Panel.MAP && r.stage==Stage.PLAY) {
                awaitEachGesture {
                    val first=awaitFirstDown(requireUnconsumed=false)
                    val aimDrag=first.position.y>size.height*.68f
                    var multi=false
                    var delta=Offset.Zero
                    do {
                        val event=awaitPointerEvent()
                        val fingers=event.changes.filter { it.pressed }
                        if(fingers.size>1) {
                            multi=true
                            orbit=Orbit(orbit.azimuth+Math.toRadians(event.calculateRotation().toDouble()),
                                (orbit.zoom*event.calculateZoom()).coerceIn(.68f,2.6f))
                        } else if(!multi && fingers.size==1) {
                            val change=fingers.first()
                            val shift=change.position-change.previousPosition
                            delta+=shift
                            if(abs(delta.x)>viewConfiguration.touchSlop && abs(delta.x)>abs(delta.y)) {
                                if(aimDrag) {
                                    a.aim=(a.aim+shift.x/size.width*.9).coerceIn(-1.25,1.25)
                                    a.hint=""
                                } else orbit=orbit.copy(azimuth=orbit.azimuth+shift.x/size.width*3.8)
                            }
                        }
                        if(multi || delta.getDistance()>viewConfiguration.touchSlop)
                            event.changes.forEach { it.consume() }
                    } while(event.changes.any { it.pressed })
                    if(!multi && delta.y>size.height*.045f && delta.y>abs(delta.x)*1.4f) angled=false
                }
                return@pointerInput
            }
            var drag = 0f
            var vertical=false
            var locked=false
            detectDragGestures(onDragStart = { drag=0f; locked=false },
                onDragEnd = { if (mode == Panel.TOUCH && target == Phase.ARMED) a.release() },
                onDragCancel = { a.pull(0.0) }) { change, amount ->
                change.consume()
                if (mode == Panel.MAP && r.stage == Stage.PLAY) {
                    if(!locked) {
                        vertical=abs(amount.y)>abs(amount.x)*1.4f
                        locked=true
                    }
                    if(vertical) {
                        drag+=amount.y
                        if(abs(drag)>size.height*.045f) setAngle(drag<0)
                    } else {
                        a.aim = (a.aim + amount.x/size.width*0.9).coerceIn(-1.25,1.25)
                        a.hint = ""
                    }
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
        // A new hole opens as a vector plan. Start the dedicated GL worker
        // only on a 3D request or while arming an aerial shot, then reuse it.
        var warmed by remember(r.holeIndex) { mutableStateOf(false) }
        val wants3D=camera!=CameraMode.TOP && (angled ||
            (!a.reduced && club!=Club.PUTTER && (motion || flight!=null)))
        if(wants3D && !warmed) SideEffect { warmed=true }
        LaunchedEffect(camera,transition) {
            if(camera==CameraMode.TOP) {
                snapshotFlow { transition.value }.first { it>=1f }
                warmed=false
            }
        }
        val surface=if(wants3D || warmed) courseSurface(r.hole(),playfield=true) else null
        val tilt=animateFloatAsState(if(angled && surface?.loading!=true) 1f else 0f,
            tween(if(a.reduced) 0 else 680,easing=FastOutSlowInEasing),label="course tilt")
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
                        if (terrain!=null && arrival.value < 1f) finalShot?.let {
                            c.course(terrain,w,height,it.from,0f,pulse.value,it,1f,0f,0f,density=scale)
                        }
                        c.drawCircle(w/2,height*.515f,height*arrival.value,paint(LOCK))
                        if (!a.reduced && arrival.value<1f) c.burst(w,height,arrival.value,r.shots<r.hole().par)
                    } else if (terrain!=null && lens < 1f && (!done || arrival.value < 1f)) {
                        c.course(terrain,w,height,current,Math.toDegrees(a.aim).toFloat(),pulse.value,
                            flight,t.value,progress.value,arrival.value,forecast,route,tilt.value,!a.reduced,orbit,surface,camera,scale,change,transition.value)
                    }
                    if (lens > 0f && !done) {
                        // Grow the dial out of the tee. On impact it shrinks back into the ball.
                        c.withSave {
                            val cy = height*(0.738f - 0.238f*lens)
                            if(lens<1f || w>height) c.clipPath(android.graphics.Path().apply {
                                addCircle(w/2,cy,height*0.75f*lens,android.graphics.Path.Direction.CW)
                            })
                            c.translate(0f,cy-height/2)
                            c.instrument(w,height,a.meter,a.power.toFloat(),pulse.value,green.value,mode == Panel.SENSOR,a.left)
                        }
                    }
                    if (done) {
                        if (arrival.value >= 1f) c.drawColor(LOCK.toInt())
                        if(!win) {
                            val pop = arrival.value
                            c.drawCircle(w/2,height/2,69f*pop,paint(0x89ffffff,1f))
                            c.drawCircle(w/2,height/2,81f*pop,paint(0x45ffffff,1f))
                            c.ball(w/2,height/2,42f*pop)
                        }
                    }
                }
            }
        }
        Header(a)
        when {
            motion -> MotionLabels(a,h)
            done -> if (arrival.value > 0.55f) Finish(a,r,h)
            flight != null -> FlightLabels(h,flight,t.asState())
            mode==Panel.FLIGHT -> Unit
            terrain==null -> CenterAt(0.dp) { Label(current.hole().name,21) }
            walk && route.isEmpty() -> CenterAt(h*.35f) { Label("正在规划步行路线",17) }
            else -> PlayLabels(a,current,h,walk,forecast,angled,(required-current.credit).coerceAtLeast(0))
        }
        if((mode==Panel.MAP && r.stage==Stage.PLAY) || mode==Panel.FLIGHT) {
            CameraShelf(camera,h,mode==Panel.MAP,angled,{ setAngle(!angled) }) { next ->
                selectCamera(next)
                orbit=Orbit()
                if(mode==Panel.MAP) setAngle(next!=CameraMode.TOP)
            }
        }
        if (a.debug && BuildConfig.DEBUG) Diagnostics(a,r,required)
        if (mode == Panel.SAFETY) Lesson(a)
        if (mode == Panel.PAUSE) Settings(a)
        if (mode == Panel.BAG) Bag(a,r)
        if (mode == Panel.GUIDE) Atlas(a,r)
        if (mode == Panel.TRANSFER) r.teeWalk()?.let { TeeTransfer(a,r,it) }
        if (mode == Panel.WALLET) StepBalance(a,r.teeWalk()?.steps ?:
            if(walk && route.isNotEmpty()) (required-current.credit).coerceAtLeast(0) else 0)
        if (mode == Panel.REVIEW) Review(a,a.review!!)
    }
}
