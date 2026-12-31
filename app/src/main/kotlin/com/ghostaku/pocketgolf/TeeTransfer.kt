package com.ghostaku.pocketgolf

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.min

// Fit both tees and the full connecting path in the viewport, without
// changing the metre scale used by the atlas or the ledger.
private class Framing(route:TeeWalk,w:Float,h:Float,density:Float) {
    private val left=route.points.minOf { it.x }
    private val right=route.points.maxOf { it.x }
    private val top=route.points.minOf { it.y }
    private val bottom=route.points.maxOf { it.y }
    val zoom=min(w*.69f/(right-left).coerceAtLeast(32f),h*.57f/(bottom-top).coerceAtLeast(32f))
    val x=w*.5f-(right+left)*zoom*.5f
    val y=h*.5f-(top+bottom)*zoom*.5f
    val path=Path().apply {
        route.points.forEachIndexed { i,p ->
            if(i==0) moveTo(x+p.x*zoom,y+p.y*zoom) else lineTo(x+p.x*zoom,y+p.y*zoom)
        }
    }
    val measure=PathMeasure(path,false)
    val marker=FloatArray(2)
    val line=paint(BLUE,3f*density).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
}

@Composable
internal fun TeeTransfer(a:MainActivity,r:Round,route:TeeWalk) {
    val art=rememberBayArt()
    val balance=a.wallet.available
    val ready=balance>=route.steps
    val hole=Bay.holes[route.to]
    val busy=a.spending
    val progress=remember(r.id) { Animatable(if(a.reduced) 1f else 0f) }
    LaunchedEffect(progress) {
        if(progress.value<1f) progress.animateTo(1f,tween(1300,easing=FastOutSlowInEasing))
    }
    Column(Modifier.fillMaxSize().background(Paper).clickable(enabled=false){}.systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            Action("‹  本洞成绩",a::cancel,Primary)
            Action(fmt("余额  %,d 步  ›",balance),a::showWallet,Accent)
        }
        Column(Modifier.padding(start=24.dp,bottom=12.dp)) {
            Label(fmt("%02d  %s   →   %02d  %s",route.from+1,r.hole().name,route.to+1,hole.name),18,
                weight=FontWeight.Bold)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Readout(route.steps.toString(),"步",62)
                Spacer(Modifier.width(20.dp))
                Label(fmt("%.1f 米  ·  PAR %d",route.metres,hole.par),16,Muted)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()
            .semantics { contentDescription="从${r.hole().name}果岭步行至${hole.name}发球台" }) {
            val density=androidx.compose.ui.platform.LocalDensity.current.density
            val view=remember(route,constraints,density) {
                Framing(route,constraints.maxWidth.toFloat(),constraints.maxHeight.toFloat(),density)
            }
            // The map never reads the animation clock. Only the marker layer moves.
            Canvas(Modifier.fillMaxSize()) {
                val w=size.width
                val h=size.height
                drawIntoCanvas { graphics ->
                    val c=graphics.nativeCanvas
                    c.withSave {
                        clipRect(0f,0f,w,h)
                        drawColor(OCEAN.toInt())
                        translate(view.x,view.y)
                        scale(view.zoom,view.zoom)
                        art?.draw(this,route.to,r)
                    }
                    c.drawPath(view.path,Paint(view.line).apply { color=WHITE.toInt(); strokeWidth=7f*density })
                    c.drawPath(view.path,view.line)
                    val start=route.points.first()
                    val end=route.points.last()
                    c.withSave {
                        translate(view.x+start.x*view.zoom,view.y+start.y*view.zoom)
                        scale(density*.74f,density*.74f)
                        pin(0f,0f,false,1f,3f)
                    }
                    val tx=view.x+end.x*view.zoom
                    val ty=view.y+end.y*view.zoom
                    c.drawCircle(tx,ty,17*density,paint(WHITE))
                    c.drawCircle(tx,ty,14*density,paint(BLUE))
                    c.ruler(w*.5f,h-20*density,view.zoom*ATLAS_SCALE,density)
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                view.measure.getPosTan(view.measure.length*progress.value,view.marker,null)
                drawIntoCanvas { it.nativeCanvas.ball(view.marker[0],view.marker[1],9f*density) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Label(when {
                a.hint.isNotEmpty() -> a.hint
                !ready -> "还差 ${route.steps-balance} 步，成绩已保存"
                else -> "抵达发球台后还剩 ${balance-route.steps} 步"
            },15,Muted)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(56.dp).background(Accent,CircleShape)
                .clickable(enabled=!busy,role=Role.Button) {
                    if(ready) a.crossToTee(route,false) else a.showWallet()
                },contentAlignment=Alignment.Center) {
                Label(when {
                    busy -> "前往发球台…"
                    ready -> "使用 ${route.steps} 步前往第 ${route.to+1} 洞  →"
                    else -> "查看步数来源与余额  ›"
                },17,Color.White,weight=FontWeight.Bold)
            }
            Action("辅助移动 · 不计步",{ a.crossToTee(route,true) },Muted,14)
        }
    }
}
