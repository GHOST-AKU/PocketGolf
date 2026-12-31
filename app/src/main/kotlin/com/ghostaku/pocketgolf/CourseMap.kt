package com.ghostaku.pocketgolf

import android.graphics.Canvas as MapCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.*

// Callouts live beside the playing line. The very short opening hole and
// the island green need their own clear space even at the overview scale.
private val badges=listOf(
    Offset(155f,190f),Offset(61f,200f),Offset(37f,81f),
    Offset(168f,56f),Offset(294f,78f),Offset(341f,151f),
    Offset(234f,175f),Offset(216f,63f),Offset(119f,150f),
    Offset(130f,285f),Offset(75f,319f),Offset(98f,421f),
    Offset(181f,427f),Offset(320f,444f),Offset(342f,306f),
    Offset(189f,250f),Offset(110f,307f),Offset(150f,386f)
)

private class AtlasViewport(val w:Float,val h:Float,val dp:Float) {
    private val fit=min(w/386f,h/494f)
    private val middle=Offset(w*.5f,h*.5f)
    private val centre=Offset(190f,240f)
    var zoom by mutableFloatStateOf(1f)
        private set
    private var pan by mutableStateOf(Offset.Zero)
    val scale get()=fit*zoom
    private val origin get()=middle+pan-centre*scale
    private fun clamp(x:Float,max:Float)=x.coerceIn(-max.coerceAtLeast(0f),max.coerceAtLeast(0f))
    private fun move(p:Offset) {
        pan=Offset(clamp(p.x,scale*193-w/2),clamp(p.y,scale*247-h/2))
    }
    fun transform(focus:Offset,shift:Offset,factor:Float) {
        val point=(focus-origin)/scale
        zoom=(zoom*factor).coerceIn(1f,4f)
        move(focus+shift-middle-(point-centre)*scale)
    }
    fun reset() { zoom=1f; pan=Offset.Zero }
    fun focus(i:Int) {
        val s=bayLayout[i]
        if(zoom>1f) move((centre-Offset(s.x+s.dx*.5f,s.y+s.dy*.5f))*scale)
    }
    fun pick(p:Offset):Int? {
        val local=(p-origin)/scale
        val label=badges.indices.minBy { (local-badges[it]).getDistance() }
        if((local-badges[label]).getDistance()*scale<19f*dp) return label
        val i=bayLayout.indices.minBy { bayLayout[it].distance(local.x,local.y) }
        return i.takeIf { bayLayout[it].distance(local.x,local.y)<max(12f,18f*dp/scale) }
    }
    private val type=paint(WHITE).apply { textAlign=Paint.Align.CENTER; typeface=Typeface.DEFAULT_BOLD }
    private val disk=paint(WHITE)
    private val stem=paint(WHITE,1.3f*dp)
    private val numbers=List(18) { (it+1).toString() }
    fun draw(c:MapCanvas,art:BayArtwork,selected:Int,r:Round) {
        val o=origin
        val m=scale
        c.withSave {
            translate(o.x,o.y)
            scale(m,m)
            art.draw(this,selected,r)
        }
        val size=min(dp,m*1.25f)
        fun badge(i:Int) {
            val s=bayLayout[i]
            val p=o+badges[i]*m
            val x=o.x+s.x*m
            val y=o.y+s.y*m
            val active=i==selected
            val complete=r.id>0 && (i<r.holeIndex || i==r.holeIndex && r.stage==Stage.WON)
            val rad=if(active) 15f*size else 10.5f*size
            if(p.x < -rad || p.x>w+rad || p.y < -rad || p.y>h+rad) return
            val tint=when {
                active -> RED
                complete -> WHITE
                i==r.holeIndex -> BLUE
                else -> 0xff063c37L
            }
            if(zoom<2.2f || active) {
                stem.color=if(active) RED.toInt() else 0xadffffff.toInt()
                drawStem(c,p,x,y,max(4f*m,rad*.43f))
            }
            disk.color=WHITE.toInt()
            c.drawCircle(p.x,p.y,rad+size*(if(active) 2.6f else .95f),disk)
            disk.color=tint.toInt()
            c.drawCircle(p.x,p.y,rad,disk)
            type.textSize=size*if(active) 16f else 11f
            type.color=if(tint==WHITE) INK.toInt() else WHITE.toInt()
            c.drawText(numbers[i],p.x,p.y-(type.ascent()+type.descent())/2,type)
        }
        for(i in bayLayout.indices) if(i!=selected) badge(i)
        badge(selected)
    }
    private fun drawStem(c:MapCanvas,p:Offset,x:Float,y:Float,gap:Float) {
        val delta=p-Offset(x,y)
        val d=delta.getDistance()
        if(d>gap) c.drawLine(x+delta.x*gap/d,y+delta.y*gap/d,p.x,p.y,stem)
    }
}

@Composable
private fun HoleArrow(forward:Boolean,onClick:()->Unit) {
    Box(Modifier.size(44.dp).semantics { contentDescription=if(forward) "下一洞" else "上一洞" }
        .clickable(role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(32.dp)) {
            val u=size.width/32f
            val dx=if(forward) 1f else -1f
            drawCircle(Color(0xffe6ece6))
            for(side in listOf(-1,1)) drawLine(Primary,Offset((16-2*dx)*u,(16+side*6)*u),
                Offset((16+4*dx)*u,16*u),1.9f*u)
        }
    }
}

@Composable
private fun HoleCard(a:MainActivity,r:Round,i:Int,select:(Int)->Unit,guide:()->Unit) {
    val h=Bay.holes[i]
    val won=i==r.holeIndex && r.stage==Stage.WON
    val score=if(won || !a.single && i<r.holeIndex) r.scores().getOrNull(i) else null
    Column(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(topStart=26.dp,topEnd=26.dp))
        .navigationBarsPadding().padding(horizontal=18.dp,vertical=10.dp)
        .pointerInput(i) {
            var distance=0f
            detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={
                if(abs(distance)>size.width*.12f) select(if(distance<0) i+1 else i-1)
            }) { change,dx -> change.consume(); distance+=dx }
        }) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Label(fmt("%02d",i+1),45,Accent,-2.4f,FontWeight.Bold)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f).clickable { guide() }) {
                Label(h.name,23,Primary,-.8f,FontWeight.Bold)
                Label("PAR ${h.par}   /   ${h.length.toInt()} m"+(score?.let { "   ·   $it 杆" } ?: ""),14,Muted)
            }
            HoleArrow(false) { select(i-1) }
            HoleArrow(true) { select(i+1) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            CourseCharacter(h)
            Label(if(!a.single && i<teeWalks.size) "转场 ${teeWalks[i].steps} 步" else h.district,13,Muted)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(48.dp).clickable(role=Role.Button,onClick=guide),
                contentAlignment=Alignment.CenterStart) {
                Label("球道攻略  ↗",16,Primary,weight=FontWeight.SemiBold)
            }
            Box(Modifier.weight(1.45f).height(48.dp).background(Accent,CircleShape)
                .clickable(role=Role.Button) { a.startSingle(i) },contentAlignment=Alignment.Center) {
                Label(if(a.single && i==r.holeIndex) "重新开球" else "单洞练习  →",17,Color.White,weight=FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun Atlas(a:MainActivity,r:Round) {
    var selected by remember { mutableIntStateOf(r.holeIndex) }
    var detail by remember { mutableStateOf(false) }
    val art=rememberBayArt()
    if(detail) {
        BackHandler { detail=false }
        HoleDetail(a,r,selected,{ selected=it },{ detail=false })
        return
    }
    val density=LocalDensity.current.density
    var viewport by remember { mutableStateOf<AtlasViewport?>(null) }
    fun select(value:Int) {
        selected=(value+bayLayout.size)%bayLayout.size
        viewport?.focus(selected)
    }
    Column(Modifier.fillMaxSize().background(Color(OCEAN)).clickable(enabled=false){}.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=14.dp,top=4.dp,bottom=4.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("潮汐湾",29,Color.White,-1.2f,FontWeight.Bold)
                Label("18 洞   /   PAR ${Bay.par}   /   ${Bay.length} m",13,Color.White,weight=FontWeight.SemiBold)
            }
            if(a.single) Action("回正式局",a::resumeOfficial,Color.White,14)
            Box(Modifier.size(46.dp).semantics { contentDescription="返回球场" }
                .clickable(role=Role.Button) { a.cancel() },contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(36.dp)) {
                    val u=size.width/36
                    drawCircle(Color.White.copy(alpha=.94f))
                    for(dir in listOf(-1,1)) drawLine(Primary,Offset(12*u,(18+dir*6)*u),Offset(24*u,(18-dir*6)*u),2*u)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            val view=remember(constraints,density) {
                AtlasViewport(constraints.maxWidth.toFloat(),constraints.maxHeight.toFloat(),density)
            }
            SideEffect { viewport=view }
            val current by rememberUpdatedState(selected)
            Canvas(Modifier.fillMaxSize().semantics { contentDescription="潮汐湾全场图，点选球道，双指缩放" }
                .pointerInput(view) {
                    detectTapGestures(onDoubleTap={ pos ->
                        if(view.zoom>1f) view.reset() else view.transform(pos,Offset.Zero,2.3f)
                    }) { pos ->
                        view.pick(pos)?.let { if(it==current) detail=true else selected=it }
                    }
                }.pointerInput(view) {
                    detectTransformGestures { centre,pan,scale,_ -> view.transform(centre,pan,scale) }
                }) {
                if(art!=null) drawIntoCanvas { view.draw(it.nativeCanvas,art,selected,r) }
            }
            if(art==null) Label("潮汐湾",18,Color.White,modifier=Modifier.align(Alignment.Center))
            if(view.zoom>1f) {
                BackHandler { view.reset() }
                Box(Modifier.align(Alignment.TopEnd).padding(end=16.dp,top=6.dp)
                    .background(Paper,CircleShape).clickable { view.reset() }.padding(16.dp,10.dp)) {
                    Label("全场",14,Accent,weight=FontWeight.Bold)
                }
            }
            Canvas(Modifier.align(Alignment.BottomStart).size(96.dp,37.dp)) {
                val unit=view.scale*ATLAS_SCALE
                val distance=rulerUnit(unit*2.7f/density)
                val len=unit*distance
                val u=density
                val x=15*u
                drawIntoCanvas { g ->
                    val c=g.nativeCanvas
                    val p=paint(WHITE).apply { textSize=11f*u; typeface=Typeface.DEFAULT_BOLD }
                    c.drawText("${distance.roundToInt()} m",x,14*u,p)
                    c.drawRect(x,20*u,x+len,22*u,p)
                    c.drawRect(x,17*u,x+1.5f*u,22*u,p)
                    c.drawRect(x+len-1.5f*u,17*u,x+len,22*u,p)
                }
            }
        }
        HoleCard(a,r,selected,::select) { detail=true }
    }
}
