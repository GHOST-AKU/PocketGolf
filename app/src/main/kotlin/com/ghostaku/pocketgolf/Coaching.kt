package com.ghostaku.pocketgolf

import android.graphics.RectF
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withClip
import androidx.core.graphics.withScale
import golf.*
import kotlin.math.*

internal fun direction(r: Round): String {
    val putt = r.putt()
    val h = r.hole()
    val vector = if (putt) h.slopeAt(r.pos()) else h.wind
    if (vector.length()==0.0) return "静风"
    val angle = atan2(vector.x,vector.y)-atan2(-r.x,h.length-r.y)
    val arrows="↑↗→↘↓↙←↖"
    val arrow = arrows[((angle*4/PI).roundToInt()+8)%8]
    return if (putt) fmt("下坡 %s %.1f%%",arrow,100*vector.length())
    else fmt("风 %s %.1f m/s",arrow,vector.length())
}

@Composable
private fun Sheet(title:String, close:()->Unit, content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().background(Paper).clickable(enabled=false) {}.systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=9.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Label(title,18,Primary,-.7f,FontWeight.Bold)
            Action("返回",close,Primary)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun Pages(index:Int,count:Int,change:(Int)->Unit, body:@Composable (Int)->Unit) {
    fun step(by:Int) = change((index+count+by)%count)
    Column(Modifier.fillMaxWidth().pointerInput(index) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart={ distance=0f },onDragEnd={
            if (abs(distance)>size.width*.11f) step(if (distance<0) 1 else -1)
        }) { event,dx -> distance+=dx; event.consume() }
    },horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Action("‹  上一个",{ step(-1) },Accent,14)
            Label(fmt("%02d    /    %02d",index+1,count),15,weight=FontWeight.Bold)
            Action("下一个  ›",{ step(1) },Accent,14)
        }
        Crossfade(index,animationSpec=tween(210),label="page") { page -> body(page) }
    }
}

// Cross-section follows the travelled horizontal arc. A rebounding ball can
// travel farther than the tee-to-finish distance. Keep it inside the profile.
@Composable
private fun Profile(shot:Shot,hole:Hole) {
    val path=shot.path
    val metres=remember(shot) {
        DoubleArray(path.size).apply {
            for(i in 1 until size) this[i]=this[i-1]+hypot(path[i].x-path[i-1].x,path[i].y-path[i-1].y)
        }
    }
    val ground=remember(shot,hole) { path.map(hole::height) }
    Canvas(Modifier.fillMaxWidth().height(102.dp)) {
        val total=max(.01,metres.last())
        val minZ=ground.min()
        val maxZ=max(minZ+1.5,path.indices.maxOf { ground[it]+path[it].z })
        fun x(i:Int)=(size.width*(.035+.93*metres[i]/total)).toFloat()
        fun y(z:Double)=(size.height*(.81-.70*(z-minZ)/(maxZ-minZ))).toFloat()
        val land=Path()
        val track=Path()
        land.moveTo(x(0),size.height*.90f)
        for(i in path.indices) {
            land.lineTo(x(i),y(ground[i]))
            val h=y(ground[i]+path[i].z)
            if(i==0) track.moveTo(x(i),h) else track.lineTo(x(i),h)
        }
        land.lineTo(x(path.lastIndex),size.height*.90f)
        land.close()
        drawPath(land,Color(0xffb2f44a))
        drawPath(track,Accent,style=Stroke(2.4.dp.toPx()))
        for(hit in shot.impacts) {
            val i=hit.index
            drawCircle(Color(RED),4.dp.toPx(),Offset(x(i),y(ground[i]+path[i].z)))
        }
        drawCircle(Primary,4.dp.toPx(),Offset(x(0),y(ground.first())))
        drawCircle(Color(RED),5.dp.toPx(),Offset(x(path.lastIndex),y(ground.last())))
    }
}

@Composable
private fun ClubArt(club:Club) {
    Canvas(Modifier.fillMaxWidth().height(174.dp)) {
        drawIntoCanvas {
            val c=it.nativeCanvas
            val scale=min(size.width/330,size.height/174)
            c.save()
            c.translate(size.width/2,size.height/2)
            c.withScale(scale,scale) {
                drawCircle(0f,0f,81f,paint(if (club==Club.PUTTER) LOCK else LIME))
                for (i in -18..18) {
                    save()
                    rotate(i*5f)
                    drawLine(-95f,0f,if (i%6==0) -83f else -89f,0f,paint(INK,1f))
                    restore()
                }
                val shaft=if(club==Club.PUTTER) 35f else 119f
                drawLine(shaft,-82f,29f,39f,paint(INK,9f))
                drawLine(shaft-1,-82f,28f,39f,paint(WHITE,2f))
                when (club) {
                    Club.DRIVER -> {
                        drawPath(path("M35 36 Q40 78 -26 68 Q-91 52 -65 6 Q-46 -19 13 5 Z"),paint(INK))
                        drawPath(path("M-61 14 Q-48 -12 10 10 L24 30 Q-42 7 -61 14Z"),paint(BLUE))
                        drawLine(-43f,40f,3f,47f,paint(WHITE,2f))
                    }
                    Club.PUTTER -> {
                        drawRoundRect(-63f,35f,55f,61f,6f,6f,paint(INK))
                        drawLine(-53f,41f,46f,41f,paint(WHITE,2f))
                        drawLine(-5f,42f,-5f,57f,paint(RED,4f))
                    }
                    else -> {
                        save()
                        rotate((club.loft-30).toFloat()*.38f,27f,37f)
                        drawPath(path("M35 33 L30 61 Q-8 58 -55 46 Q-68 42 -67 28 L-60 2 Q-57 -8 -44 -3 L23 30Z"),paint(INK))
                        for (i in 0..5) drawLine(-54f-i*.7f,7f+i*6,15f-i*.7f,35f+i*3,paint(WHITE,1.25f))
                        restore()
                    }
                }
                ball(69f,55f,16f)
            }
            c.restore()
        }
    }
}

@Composable
internal fun Bag(a:MainActivity,r:Round) {
    var index by remember { mutableIntStateOf(a.club.ordinal) }
    val selected=Club.entries[index]
    val suggested=Club.recommend(r)
    Sheet("球包   /   距旗 "+fmt("%.1f m",r.distance()),a::cancel) {
        Pages(index,Club.entries.size,{index=it}) { i ->
            val club=Club.entries[i]
            val sample=forecast(r,club) { a.aim to club.reference }
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                Label(club.code+"   "+club.label,36,Primary,-1.6f,FontWeight.Bold)
                Label("参考 ${club.metres} m   /   仰角 ${club.loft.roundToInt()}°"+if (club==suggested) "   /   推荐" else "",14,Accent)
                Spacer(Modifier.height(12.dp))
                ClubArt(club)
                Spacer(Modifier.height(8.dp))
                Label(club.lesson,15,Muted)
                if(sample==null) {
                    Spacer(Modifier.height(102.dp))
                    Label("计算落点…",16,Muted)
                } else {
                    Profile(sample,r.hole())
                    Label(fmt("当前瞄准   %.1f m    ·    %s",sample.distance(),sample.lie.label),16,
                        if (sample.lie.penalty) Color(0xffbe351c) else Primary,weight=FontWeight.Bold)
                }
                Label(fmt("按 %.0f%% 虚拟初速估算",100*club.reference),13,Muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        Action("使用"+selected.label,{ a.choose(selected) },Accent,21)
        if (selected!=suggested) Action("回到推荐的"+suggested.label,{ index=suggested.ordinal },Primary)
        Action("用这支杆试挥 · 不计杆",{ a.choose(selected); a.rehearse(true) },Primary)
    }
}

@Composable
internal fun HoleDetail(a:MainActivity,r:Round,index:Int,select:(Int)->Unit,back:()->Unit) {
    var compare by remember { mutableStateOf(false) }
    var angled by remember { mutableStateOf(false) }
    Sheet("潮汐湾   /   18 洞    PAR ${Bay.par}",back) {
        Pages(index,Bay.holes.size,select) { i ->
            val hole=Bay.holes[i]
            val art=preparedTerrain(hole)
            val section=remember(i) { CourseSection(hole) }
            var station by remember(i) { mutableIntStateOf(-1) }
            val span by animateFloatAsState(if(compare) 560f else lensFor(hole.length).toFloat(),
                tween(if(a.reduced) 0 else 550),label="scale")
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                Label(hole.name,38,Primary,-1f,FontWeight.Bold)
                Label(hole.district+"   ·   PAR ${hole.par}    /    ${hole.length.toInt()} m    /    "+direction(Round(0,holeIndex=i)),15,Accent)
                Spacer(Modifier.height(4.dp))
                CourseCharacter(hole)
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(338.dp)) {
                    var warmed by remember(i) { mutableStateOf(false) }
                    if(angled && !warmed) SideEffect { warmed=true }
                    val surface=if(warmed || angled) courseSurface(hole) else null
                    val tilt by animateFloatAsState(if(angled && surface?.loading!=true) 1f else 0f,
                        tween(if(a.reduced) 0 else 680),label="guide tilt")
                    Canvas(Modifier.fillMaxSize().clickable { angled=!angled }) {
                        drawIntoCanvas {
                            val c=it.nativeCanvas
                            val density=1.dp.toPx()
                            val w=size.width/density
                            val h=size.height/density
                            val plan=MapCamera(hole.world(V()),w/2,h*.875f,h*.75f/span,0.0,0.0)
                            val cam=plan.table(hole,if(surface?.loading==true) 0f else tilt,w,h,Orbit(),guide=true)
                            val ready=surface?.display(cam,w,h)==true
                            c.withScale(density,density) {
                                c.withClip(0f,0f,w,h) {
                                    if(cam.pitch==0.0 || !ready) art?.draw(this,cam,w,h)
                                    c.ruler(w*.25f,h-18f,cam.scale)
                                    c.ball(cam.x(plan.eye),cam.y(plan.eye),8f)
                                    c.pin(cam.x(hole.world(hole.cup)),cam.y(hole.world(hole.cup)),false,0f,4f)
                                    if(station>=0) {
                                        val selected=section.samples[station]
                                        val x=cam.x(selected)
                                        val y=cam.y(selected)
                                        c.drawCircle(x,y,14f,paint(WHITE,1.5f))
                                        c.drawCircle(x,y,7.5f,paint(WHITE))
                                        c.drawCircle(x,y,5.5f,paint(BLUE))
                                    }
                                }
                            }
                        }
                    }
                    ViewSwitch(angled,Modifier.align(Alignment.BottomEnd).padding(8.dp)) { angled=!angled }
                }
                Spacer(Modifier.height(10.dp))
                Survey(section,station) { station=it }
                Spacer(Modifier.height(6.dp))
                Label(Round(0,holeIndex=i).openingLine(),15,Primary,weight=FontWeight.Bold)
                Action(if(compare) "统一比例   ·   恢复放大" else "按统一比例比较各洞",{ compare=!compare },Accent,14)
                Label(hole.tactic,16,Primary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Action("单洞开打  ·  第 ${index+1} 洞",{a.startSingle(index)},Accent,19)
        Label("单洞自由练习不扣步数，保留正式球局",13,Muted)
        Action("继续第 ${r.holeIndex+1} 洞 · "+r.hole().name,a::cancel,Primary,15)
    }
}

private fun advice(s:Shot, repeated:Boolean):String {
    val hit=s.swing.contact
    return when {
        s.lie.penalty -> "落点${s.lie.label}。正式击球会罚一杆，试试调整瞄准方向或选短一档的杆。"
        s.inCup -> "球速和方向都合适。记住这次轻摆的节奏。"
        s.impacts.isNotEmpty() -> s.impacts.first().message()+"。切到 3D 查看高度，尝试换一条路线。"
        s.lie==Lie.SAND -> "落进沙坑。换一支短杆，把落点留在坑前，或用高弹道越过它。"
        hit==null -> "点按使用球杆固定初速。手动下拉可以改变球速，对比同一支杆的不同落点。"
        hit.miss>.075 -> "这次击球偏离甜点，部分速度损失了。试着让双手更靠近起点经过。"
        abs(hit.twist)>.075 -> "触球时握姿有扭转，会影响出球方向。试着减少手腕的额外转动。"
        abs(hit.path)>.09 -> "下杆切入角改变了出球方向。可以保留这条弧线，调整瞄准来补偿。"
        s.launch.limited -> "这次已达到球杆的力度上限。想打短一点，可以缩小后摆，放缓回摆。"
        !repeated && s.club!=Club.PUTTER && s.swing.tempo<.8 -> "这次下杆比上杆用时更长。试着让转髋带动双手，连贯扫过起点。"
        s.club==Club.PUTTER -> "保持手腕稳定，用后摆长短控制滚动距离。留意果岭下坡箭头。"
        else -> "已挥过球位。下一杆试着让胸口随双手转向目标，收杆时在前脚上站稳。"
    }
}

@Composable
internal fun Review(a:MainActivity,f:Flight) {
    val s=f.shot
    Sheet(if(a.series>0) "连续试挥   /   第 ${a.series} 次" else "试挥结果   /   不计杆",{a.rehearse(false)}) {
        Label(s.club.label+"   ·   "+s.lie.label,18,Accent)
        Readout(fmt("%.1f",s.distance()),"m",72)
        Profile(s,f.from.hole())
        Spacer(Modifier.height(12.dp))
        Label(fmt("首落 %.1f m   /   滚动 %.1f m",s.carry,s.roll),16)
        Label(fmt("虚拟初速 %.1f m/s    ·    起飞 %.0f°",s.launch.speed,Math.toDegrees(s.launch.elevation)),14,Muted)
        if (s.club!=Club.PUTTER)
            Label(fmt("估算后旋 %.0f   ·   侧旋 %d rpm",s.launch.backspin,s.launch.sidespin.roundToInt()),14,Muted)
        s.impacts.firstOrNull()?.let {
            Label(fmt("%s   %.1f → %.1f m/s",it.message(),it.incomingSpeed,it.outgoingSpeed),14,Accent)
        }
        s.swing.contact?.let {
            Spacer(Modifier.height(18.dp))
            Label(fmt("上杆 %.0f°    /    下杆 %.0f 毫秒",Math.toDegrees(it.arc),it.downMillis),15,Accent)
            val tempo=if (a.series>1) "" else fmt("   ·   节奏 %.1f ∶ 1",s.swing.tempo)
            Label(fmt("触球角速度 %.2f rad/s",it.rate)+tempo,14,Muted)
        }
        Spacer(Modifier.height(20.dp))
        Label(advice(s,a.series>1),18,Primary,weight=FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        Action("再试一次",{a.rehearse(true)},Accent,20)
        if (!s.touch) Action("回看动作分解",a::showGrip,Primary)
        Action("换支球杆",a::bag,Primary)
        Action("回到正式击球",{a.rehearse(false)},Primary)
    }
}
