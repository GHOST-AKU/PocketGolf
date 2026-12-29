package com.ghostaku.pocketgolf

import android.graphics.Canvas as MapCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.*

// The placement anchors set the centre and bearing only. Every feature
// uses the same map units per metre, including the 30 m opening hole.
private const val ATLAS_SCALE=.205f
private class Bearing(val x:Int,val y:Int,val endX:Int,val endY:Int)
private class Stretch(b:Bearing,h:Hole) {
    val length=h.length.toFloat()*ATLAS_SCALE
    private val factor=length/hypot((b.endX-b.x).toFloat(),(b.endY-b.y).toFloat())
    val dx=(b.endX-b.x)*factor
    val dy=(b.endY-b.y)*factor
    val x=(b.x+b.endX-dx)/2
    val y=(b.y+b.endY-dy)/2
    val endX=x+dx
    val endY=y+dy
    fun distance(px:Float,py:Float):Float {
        val t=(((px-x)*dx+(py-y)*dy)/(length*length)).coerceIn(0f,1f)
        return hypot(px-x-t*dx,py-y-t*dy)
    }
}

private val layout=listOf(
    Bearing(164,219,118,207),Bearing(91,196,55,122),Bearing(62,95,145,35),
    Bearing(175,36,276,37),Bearing(304,53,330,128),Bearing(325,155,290,199),
    Bearing(257,184,259,79),Bearing(230,81,130,108),Bearing(132,136,212,201),
    Bearing(144,260,58,289),Bearing(50,318,75,420),Bearing(94,441,146,453),
    Bearing(173,450,273,450),Bearing(300,431,332,361),Bearing(329,332,236,258),
    Bearing(207,268,169,309),Bearing(137,313,126,407),Bearing(155,411,254,329)
).mapIndexed { i,b -> Stretch(b,Bay.holes[i]) }

private fun MapCanvas.drawAtlas(selected:Int,r:Round) {
    drawRect(0f,0f,380f,480f,paint(0xff167bff))
    val coast=path("M40 0 Q19 47 35 71 Q42 88 23 122 Q16 146 44 180 Q79 233 31 263 Q1 296 21 348 Q32 372 28 388 Q25 440 74 480 H317 Q296 461 342 417 Q368 396 361 352 Q351 325 365 287 Q374 249 340 224 Q314 207 354 168 Q380 121 351 73 Q343 58 339 0Z")
    for ((color,width) in listOf(0xff27bffcL to 14f,0xffffefa6L to 6f)) drawPath(coast,paint(color,width))
    drawPath(coast,paint(0xff1fc879))
    withSave {
        clipPath(coast)
        val random=kotlin.random.Random(690)
        val pine=paint(0xff008958)
        val canopy=paint(0xff00a967)
        repeat(1300) {
            val x=random.nextFloat()*380
            val y=random.nextFloat()*480
            if (sin(x*.061)+cos(y*.074)<-.6 || layout.any { it.distance(x,y)<14f }) return@repeat
            val rad=1+random.nextFloat()*3
            drawCircle(x+1,y+2,rad,pine)
            drawCircle(x,y,rad,canopy)
        }
        val road=paint(0xffdcfba0,2.1f)
        val path=Path().apply {
            moveTo(194f,233f)
            for ((i,s) in layout.withIndex()) {
                if(i==9) lineTo(194f,233f)
                lineTo(s.x.toFloat(),s.y.toFloat())
                lineTo(s.endX.toFloat(),s.endY.toFloat())
            }
            lineTo(194f,233f)
        }
        drawPath(path,road)
        drawRoundRect(177f,226f,209f,240f,3f,3f,paint(WHITE))
        drawRect(180f,228f,206f,234f,paint(INK))
        drawRect(191f,234f,196f,240f,paint(RED))
    }
    for(i in layout.indices) {
        val s=layout[i]
        val h=Bay.holes[i]
        withSave {
            translate(s.x.toFloat(),s.y.toFloat())
            rotate(Math.toDegrees(atan2(s.dy,s.dx).toDouble()).toFloat()+90f)
            val m=ATLAS_SCALE
            val k=m
            val turf=Path()
            for(sign in listOf(-1,1)) for(j in 0..64) {
                val y=h.length*(if(sign<0) j else 64-j)/64.0
                val cut=h.fairway(y)
                val x=((cut.center+sign*cut.half)*k).toFloat()
                if(turf.isEmpty) turf.moveTo(x,0f) else turf.lineTo(x,(-y*m).toFloat())
            }
            turf.close()
            drawPath(turf,paint(if(selected==i) WHITE else 0xff5ae956,if(selected==i) 5f else 3f))
            drawPath(turf,paint(if(selected==i) LIME else 0xffa1f53b))
            val green=Path()
            fun shape(o:Oval,shape:Path=Path()):Path {
                for(p in o.outline) {
                    val x=(p.x*k).toFloat()
                    val y=(-p.y*m).toFloat()
                    if(shape.isEmpty) shape.moveTo(x,y) else shape.lineTo(x,y)
                }
                shape.close()
                return shape
            }
            drawPath(shape(h.green,green),paint(LIME))
            for(o in h.lakes) {
                val lake=shape(o)
                withSave {
                    // Estuaries continue past the stakes. Keep the overview
                    // legible where neighbouring holes adjoin the same coast.
                    if(h.site==Site.SPIT || h.site==Site.CLIFF) {
                        val edge=(h.width*m).toFloat()
                        clipRect(-edge,-s.length-edge,edge,edge)
                    }
                    drawPath(lake,paint(0xff39dcd6,1.35f))
                    drawPath(lake,paint(0xff078bd9))
                }
                o.islet?.let { island ->
                    drawPath(shape(island.bank),paint(0xff64e956))
                    drawPath(green,paint(LIME))
                    drawLine((island.approach.x*m).toFloat(),-s.length,
                        (island.landing.x*m).toFloat(),-s.length,paint(0xffffe6a1,1.1f))
                }
            }
            for(o in h.traps) drawPath(shape(o),paint(0xffffe5a2))
            for(b in h.scenery.buildings) {
                val x=(b.origin.x*m).toFloat()
                val y=(-b.origin.y*m).toFloat()
                drawCircle(x,y,2f,paint(if(b.type==Landmark.REEF) INK else RED))
            }
            drawCircle(0f,-s.length,2.3f,paint(INK))
            if(i==r.holeIndex && r.stage!=Stage.WON) {
                val pos=(r.x*k).toFloat()
                val y=(-r.y*m).toFloat()
                drawCircle(pos,y,5.4f,paint(WHITE))
                drawCircle(pos,y,3.4f,paint(RED))
            }
        }
    }
    // 100 m bar in the central gap.
    val bar=paint(INK).apply { textSize=10f; typeface=Typeface.DEFAULT_BOLD }
    drawRoundRect(32f,222f,112f,243f,7f,7f,paint(0xedfffef6))
    drawRect(40f,232f,40f+100*ATLAS_SCALE,234f,bar)
    drawText("100 m",67f,236f,bar)
    val number=paint(WHITE).apply {
        textAlign=Paint.Align.CENTER
        typeface=Typeface.DEFAULT_BOLD
        textSize=12f
    }
    for ((i,s) in layout.withIndex()) {
        val x=s.x+if (i==0) 22f else 0f
        val y=s.y
        if(i==0) drawLine(s.x,y,x,y,paint(WHITE,1.5f))
        val active=selected==i
        val completed=r.id>0 && i<r.holeIndex || i==r.holeIndex && r.stage==Stage.WON
        val rad=if(active) 15f else 11f
        if(active || i==r.holeIndex) drawCircle(x,y,rad+2.5f,paint(WHITE))
        drawCircle(x,y,rad,paint(when {active->BLUE; i==r.holeIndex -> RED; completed -> WHITE; else -> INK}))
        number.color=(if(completed && !active && i!=r.holeIndex) INK else WHITE).toInt()
        drawText((i+1).toString(),x,y+4.3f,number)
    }
}

@Composable
internal fun Atlas(a:MainActivity,r:Round) {
    var selected by remember { mutableIntStateOf(r.holeIndex) }
    var detail by remember { mutableStateOf(false) }
    if(detail) {
        BackHandler { detail=false }
        HoleDetail(a,r,selected,{selected=it},{detail=false})
        return
    }
    val h=Bay.holes[selected]
    val score=if(a.single) r.shots.takeIf { selected==r.holeIndex && r.stage==Stage.WON } else r.scores().getOrNull(selected)?.takeIf { selected<r.holeIndex || r.stage==Stage.WON }
    Column(Modifier.fillMaxSize().background(Paper).clickable(enabled=false){}.systemBarsPadding()
        .verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start=19.dp,end=8.dp,top=6.dp,bottom=9.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Column {
                Label("潮汐湾",29,Primary,-1f,FontWeight.Bold)
                Label("18 洞   /   PAR ${Bay.par}   /   ${Bay.length} m",14,Muted)
            }
            if(a.single) Action("回正式局",a::resumeOfficial,Primary)
            Action("返回",a::cancel)
        }
        Canvas(Modifier.fillMaxWidth().aspectRatio(380f/480f)
            .semantics { contentDescription="潮汐湾全场图，点选球道或使用下方前后洞切换" }
            .pointerInput(selected) {
                detectTapGestures { pos ->
                    val x=380*pos.x/size.width
                    val y=480*pos.y/size.height
                    val i=if(hypot(x-layout[0].x-22,y-layout[0].y)<18) 0 else layout.indices.minBy { layout[it].distance(x,y) }
                    if(i==0 && hypot(x-layout[0].x-22,y-layout[0].y)<18 || layout[i].distance(x,y)<24) {
                        if(selected==i) detail=true else selected=i
                    }
                }
            }) {
            val mapWidth=size.width
            val mapHeight=size.height
            drawIntoCanvas { it.nativeCanvas.withSave {
                scale(mapWidth/380f,mapHeight/480f)
                drawAtlas(selected,r)
            } }
        }
        Row(Modifier.fillMaxWidth().padding(top=9.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            Action("‹ 上洞",{selected=(selected+17)%18})
            Column(Modifier.clickable { detail=true },horizontalAlignment=Alignment.CenterHorizontally) {
                Label(fmt("%02d   %s",selected+1,h.name),24,Primary,-.8f,FontWeight.Bold)
                Label(h.district+"   ·   PAR ${h.par}   ·   ${h.length.toInt()} m",14,Muted)
            }
            Action("下洞 ›",{selected=(selected+1)%18})
        }
        CourseCharacter(h)
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=5.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly) {
            Action(if(score==null) "球道攻略" else "${score} 杆 · 攻略",{detail=true},Primary)
            Box(Modifier.background(Accent,androidx.compose.foundation.shape.CircleShape)
                .clickable { a.startSingle(selected) }.padding(horizontal=24.dp,vertical=14.dp)) {
                Label(if(a.single && selected==r.holeIndex) "重新开球" else "单洞开打  ↗",17,
                    androidx.compose.ui.graphics.Color.White,weight=FontWeight.Bold)
            }
        }
        Label("点球道选洞  ·  单洞不扣步数，不影响正式局",13,Muted)
        Spacer(Modifier.height(16.dp))
    }
}
