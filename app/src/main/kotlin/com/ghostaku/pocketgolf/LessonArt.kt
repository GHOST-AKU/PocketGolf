package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import kotlin.math.*

private const val NAVY=0xff102748
private const val DARK=0xff071929
private const val SKIN=0xffce7947
private const val LIGHT=0xfff5ab71

// A face-on mirror. The lead foot is on screen left for right-handed play.
// All joints share one coordinate system; the phone and shaft follow both hands.
internal fun Canvas.golfLesson(w:Float,h:Float,phase:Int,p:Float,putt:Boolean,left:Boolean) = withSave {
    val unit=min(w/368f,h/286f)
    translate(w/2,h/2)
    scale(if(left) -unit else unit,unit)
    translate(0f,-138f)
    fun ease(t:Float):Float {
        val a=t.coerceIn(0f,1f)
        return a*a*(3-2*a)
    }
    val t=ease((p-.09f)/.72f)
    val back = when(phase) { 1->t; 2->1-ease(p/.78f); else->0f }
    val finish = when(phase) { 2->.20f*ease((p-.78f)/.22f); 3->.20f+.80f*t; else->0f }
    val rock = back-finish
    val turn=if(putt) 0f else rock
    val shift=if(putt) 0f else when(phase) {
        1->t*3
        2->3-12*ease(p/.60f)
        3->-9-4*t
        else->0f
    }
    val load=if (putt) 0f else finish
    val span=if(putt) 34f else 43f
    val shoulderY=if(putt) 88f else 81f-load*5
    val shoulderX=shift*.68f
    val shoulderHalf=31f-11*abs(turn)
    val tilt=rock*(if(putt) 5f else 14f)
    val hipHalf=22f-6f*abs(turn)
    val handsX=shoulderX+rock*(if(putt) 15f else 50f)
    val handsY=157f-rock*rock*(if(putt) 1.5f else 20f)
    val shaftAngle=rock*(if(putt) 9f else 46f)
    val bx=handsX+sin(Math.toRadians(shaftAngle.toDouble())).toFloat()*107f
    val by=handsY+cos(Math.toRadians(shaftAngle.toDouble())).toFloat()*107f
    val ballTime=if(phase==3) .28f+.72f*t else if(phase==2) .28f*ease((p-.78f)/.22f) else 0f
    fun line(x:Float,y:Float,x2:Float,y2:Float,width:Float,color:Long) {
        drawLine(x,y,x2,y2,paint(color,width).apply{ strokeCap=Paint.Cap.ROUND })
    }
    fun cue(x:Float,y:Float,r:Float) {
        drawCircle(x,y,r+3f,paint(WHITE,2f))
        drawCircle(x,y,r,paint(RED,2.3f))
    }
    drawCircle(0f,142f,126f,paint(0xffe3edff))
    drawArc(-126f,16f,126f,268f,0f,180f,true,paint(LIME))
    drawOval(-106f,239f,106f,261f,paint(0x25102d22))
    // Direction to the pin and ground line.
    line(-166f,264f,166f,264f,1f,0x66102d22)
    line(-156f,263f,-156f,208f,2f,INK)
    drawPath(path("M-155 208 L-128 217 L-155 226Z"),paint(RED))
    drawOval(-164f,261f,-148f,266f,paint(INK))
    if (phase>0) {
        val arc=Path()
        for (i in -28..28) {
            val f=i/28f
            val rad=Math.toRadians((f*(if(putt) 9 else 46)).toDouble())
            val x=f*(if(putt) 15f else 50f)+107f*sin(rad).toFloat()
            val y=157f-f*f*(if(putt) 1.5f else 20f)+107f*cos(rad).toFloat()
            if (i == -28) arc.moveTo(x,y) else arc.lineTo(x,y)
            if (i%4==0) drawCircle(x,y,1.8f,paint(0xff407841))
        }
        drawPath(arc,paint(0x88407841,1.3f))
    }
    // Feet stay planted through impact. The trail heel releases on the finish.
    for (side in listOf(1,-1)) {
        val trail=side==1
        val hip=shift+side*hipHalf*.72f
        val foot=side*span
        val knee=side*(span-10f)+shift*(if(trail) 1.68f else .68f)
        // Pivot the trail shoe about its toe so the sole never floats.
        val release=if(trail) load*36f else 0f
        val rad=Math.toRadians(release.toDouble())
        val heel=24f*sin(rad).toFloat()+9f*(cos(rad).toFloat()-1)
        val leg=if (trail) DARK else NAVY
        val ankle=foot+24f*(1-cos(rad).toFloat())+9f*sin(rad).toFloat()
        line(hip,145f,knee,195f,24f,leg)
        line(knee,195f,ankle,238f-heel,19f,leg)
        line(ankle,235f-heel,ankle,244f-heel,13f,WHITE)
        withTranslation(ankle,245f-heel) {
            if (trail) rotate(release)
            scale(side.toFloat(),1f)
            drawPath(path("M-10 -5 L5 -7 Q10 -2 21 1 Q27 3 25 9 L-10 9Z"),paint(WHITE))
            line(-9f,9f,24f,9f,3f,NAVY)
            line(4f,0f,13f,3f,2.8f,BLUE)
        }
    }
    drawRoundRect(shift-hipHalf-4,129f,shift+hipHalf+4,160f,10f,10f,paint(NAVY))
    val x1=shoulderX-shoulderHalf
    val x2=shoulderX+shoulderHalf
    val y1=shoulderY+tilt
    val y2=shoulderY-tilt
    line(shoulderX,shoulderY,shoulderX,shoulderY-28,18f,SKIN)
    val shirt=Path().apply {
        moveTo(x1,y1-7)
        quadTo(shoulderX,shoulderY-24,x2,y2-7)
        lineTo(shift+hipHalf+2,140f)
        lineTo(shift-hipHalf-2,140f)
        close()
    }
    drawPath(shirt,paint(BLUE))
    line(shift-hipHalf,140f,shift+hipHalf,140f,4f,DARK)
    line(shift-4f-6*turn,140f,shift+4f-6*turn,140f,4f,WHITE)
    withTranslation(shoulderX,shoulderY-8) {
        rotate(-tilt)
        drawPath(path("M-14 -7 L0 9 L14 -7 L7 -10 L0 -1 L-7 -10Z"),paint(WHITE))
    }
    // Head and cap. The eyes stay near the ball until the follow-through.
    withTranslation(shoulderX*.65f,shoulderY-35) {
        rotate(6f*turn)
        drawCircle(0f,-3f,20.5f,paint(DARK))
        drawRoundRect(-16f,-9f,16f,21f,13f,14f,paint(LIGHT))
        drawCircle(16f,5f,3.5f,paint(SKIN))
        drawCircle(-16f,5f,3.5f,paint(SKIN))
        line(-7f-4*load,8f,-6f-4*load,8f,2.5f,DARK)
        line(5f-4*load,8f,6f-4*load,8f,2.5f,DARK)
        drawPath(path("M-21 -4 Q-22 -25 0 -25 Q21 -25 21 -4Z"),paint(WHITE))
        drawRoundRect(-22f-load*5,-6f,22f-load*5,1f,4f,4f,paint(WHITE))
        drawOval(-18f-load*5,-3f,18f-load*5,4.5f,paint(0xffcbdcf6))
        drawPath(path("M-3 -21 L6 -17 L-4 -14Z"),paint(RED))
    }
    // Lead arm extends on the backswing; trail arm folds, then extends.
    for (side in listOf(1,-1)) {
        val startX=if(side==1) x2 else x1
        val startY=if(side==1) y2 else y1
        val flex=max(0f,side*turn)
        val elbowX=(startX+handsX)*.5f+side*(6f+16f*flex)
        val elbowY=(startY+handsY)*.5f+6f*flex
        line(startX,startY,elbowX,elbowY,15f,if(side==1) SKIN else LIGHT)
        line(elbowX,elbowY,handsX+side*3,handsY,12f,if(side==1) SKIN else LIGHT)
        line(startX,startY,startX*.48f+elbowX*.52f,startY*.48f+elbowY*.52f,21f,if(side==1) 0xff0034c5 else BLUE)
    }
    line(handsX,handsY,bx,by,3f,NAVY)
    line(bx,by,bx+10,by-2,6f,INK)
    withTranslation(handsX,handsY) {
        rotate(-shaftAngle)
        drawRoundRect(-10f,-16f,10f,17f,4f,4f,paint(INK))
        drawRoundRect(-7f,-13f,7f,14f,2f,2f,paint(WHITE))
        drawCircle(0f,3f,4.5f,paint(BLUE))
        line(-10f,-4f,-8f,1f,8f,LIGHT)
        line(10f,0f,8f,5f,8f,SKIN)
    }
    val ballX=-7-142*ballTime
    val ballY=261-(if(putt) 0f else 35f*sin(PI*ballTime).toFloat())
    drawCircle(ballX,ballY,7f,paint(0x44000000))
    ball(ballX,ballY,6.5f)
    when(phase) {
        0 -> cue(handsX,handsY,23f)
        1 -> cue(x1,y1,15f)
        2 -> if(putt) cue(handsX,handsY,22f) else cue(shift-hipHalf,142f,16f)
        else -> if (putt) cue(bx,by,14f) else cue(-span,243f,19f)
    }
}
