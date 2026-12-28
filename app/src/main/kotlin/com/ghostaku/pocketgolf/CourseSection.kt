package com.ghostaku.pocketgolf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import golf.*
import kotlin.math.*

internal fun Round.openingLine(): String {
    val offset=hole().site.openingDegrees
    val aim=when {
        offset<0 -> "左 ${-offset}°"
        offset>0 -> "右 $offset°"
        else -> "正前方"
    }
    val club=defaultClub()
    return "参考开球   ·   ${club.label}   $aim   ·   ${(100*club.reference).roundToInt()}%"
}

/** Vertical section on the straight line from tee to pin. Each marker
 * references a 3D sample from the same elevation field as the shot. */
internal class CourseSection(val hole:Hole) {
    val samples=List(241) { hole.world(V(y=hole.length*it/240.0)) }
    val lies=samples.map(hole::lie)
    val high=samples.maxOf { it.z }
    val low=samples.minOf { it.z }
    fun note(index:Int):String {
        if(index<0) return fmt("直线起伏 %.1f m   ·   ",high-low)+elevationLabel(hole)
        val p=samples[index]
        val surface=if(lies[index]==Lie.WATER) "水面" else lies[index].label
        return fmt("距发球台 %.1f m   ·   %s   ·   %+.1f m",p.y,surface,p.z-samples.first().z)
    }
}

@Composable
internal fun Survey(section:CourseSection,index:Int,move:(Int)->Unit) {
    val points=section.samples
    val n=points.lastIndex
    fun position(x:Float,w:Int)=(x/w*n).roundToInt().coerceIn(0,n)
    val info=section.note(index)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Label(info,13,if(index<0) Primary else Accent,weight=FontWeight.Bold)
        Label(if(index<0) "滑动查高差" else "攻旗直线",13,Muted)
    }
    Canvas(Modifier.fillMaxWidth().height(64.dp)
        .semantics {
            contentDescription="发球台至旗杆直线剖面，$info"
            setProgress { v -> move((v*n).roundToInt().coerceIn(0,n)); true }
            progressBarRangeInfo=ProgressBarRangeInfo(index.coerceAtLeast(0).toFloat()/n,0f..1f,n-1)
        }
        .pointerInput(section) {
            detectTapGestures { move(position(it.x,size.width)) }
        }
        .pointerInput(section) {
            detectHorizontalDragGestures { event,_ ->
                event.consume()
                move(position(event.position.x,size.width))
            }
        }) {
        val floor=size.height-6.dp.toPx()
        val range=max(2.5,section.high-section.low)
        val dy=(floor-10.dp.toPx())/range
        fun spot(i:Int)=Offset(size.width*i/n,(floor-(points[i].z-section.low)*dy).toFloat())
        val shape=Path().apply {
            moveTo(0f,floor)
            for(i in 0..n) {
                val p=spot(i)
                lineTo(p.x,p.y)
            }
            lineTo(size.width,floor)
            close()
        }
        drawPath(shape,Color(0xffbcf853))
        for(i in 0 until n) {
            val a=spot(i)
            val b=spot(i+1)
            val water=section.lies[i]==Lie.WATER
            if(water) drawLine(Color(0xff86e8ff),a,Offset(a.x,floor),(b.x-a.x)*2)
            val ink=when(section.lies[i]) {
                Lie.WATER -> Accent
                Lie.SAND -> Color(0xffee7714)
                Lie.GREEN -> Color(0xff149e49)
                else -> Primary
            }
            drawLine(ink,a,b,2.dp.toPx(),StrokeCap.Round)
        }
        val width=1.dp.toPx()
        drawLine(Muted.copy(alpha=.42f),Offset(0f,floor),Offset(size.width,floor),width)
        for(i in 0..4) {
            val x=size.width*i/4f
            drawLine(Primary,Offset(x,floor),Offset(x,floor+3*width),width)
        }
        if(index>=0) {
            val p=spot(index)
            drawLine(Accent,Offset(p.x,4*width),Offset(p.x,floor),1.3f*width)
            drawCircle(Color.White,6*width,p)
            drawCircle(Accent,4*width,p)
        }
    }
}
