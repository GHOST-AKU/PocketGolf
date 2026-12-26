package com.ghostaku.pocketgolf

import android.graphics.*
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.*

// The mesh is anchored in metres to the cup. Its arrows sample the same slope
// function as the integrator, so the player can read a break before the putt.
internal fun Canvas.greenMesh(hole:Hole, px:Float,py:Float, ppm:Float, angle:Float,
                              w:Float,h:Float,pulse:Float) {
    if(ppm<10f || px !in -w..w*2 || py !in -h..h*2) return
    val alpha=((ppm-10)/15).coerceIn(0f,1f)
    withSave {
        translate(px,py)
        rotate(-Math.toDegrees(angle.toDouble()).toFloat())
        fun shape(o:Oval)=Path().apply {
            for(p in o.outline) {
                val x=p.x.toFloat()*ppm
                val y=(hole.length-p.y).toFloat()*ppm
                if(isEmpty) moveTo(x,y) else lineTo(x,y)
            }
            close()
        }
        val outline=shape(hole.green)
        clipPath(outline)
        for(trap in hole.traps) clipOutPath(shape(trap))
        for(lake in hole.lakes) clipOutPath(shape(lake))
        drawColor(Color.argb((255*alpha).toInt(),214,255,73))
        val spacing=when {
            ppm>=650 -> .1
            ppm>=280 -> .2
            ppm>=130 -> .5
            ppm>=33 -> 1.0
            else -> 2.0
        }
        val step=(ppm*spacing).toFloat()
        val n=ceil(min(hole.green.rx*1.5/spacing,1.45*h/step)).toInt()
        val m=ceil(min(hole.green.ry*1.5/spacing,1.45*h/step)).toInt()
        val ink=paint(0xff15573f,.8f)
        for(i in -n..n) {
            ink.alpha=((if(i%5==0) 65 else 32)*alpha).toInt()
            drawLine(i*step,-m*step,i*step,m*step,ink)
        }
        for(j in -m..m) {
            ink.alpha=((if(j%5==0) 65 else 32)*alpha).toInt()
            drawLine(-n*step,j*step,n*step,j*step,ink)
        }
        val flow=paint(0xff15844d,1.4f).apply { strokeCap=Paint.Cap.ROUND }
        for (i in -n until n) for(j in -m until m) {
            if((i+j)%2!=0) continue
            val x=(i+.5f)*step
            val y=(j+.5f)*step
            if(hypot(x,y)>h*1.18f) continue
            val slope=hole.slopeAt(hole.cup+V(x/ppm.toDouble(),-y/ppm.toDouble()))
            val unit=slope.unit()
            val dx=unit.x.toFloat()
            val dy=-unit.y.toFloat()
            val a=(slope.length()*400).toFloat().coerceIn(2f,7f)
            val drift=(pulse-.5f)*a*2.5f
            val tx=x+dx*drift
            val ty=y+dy*drift
            flow.alpha=(alpha*(65+50*sin(PI*pulse))).toInt()
            drawLine(tx,ty,tx-dx*a+dy*3,ty-dy*a-dx*3,flow)
            drawLine(tx,ty,tx-dx*a-dy*3,ty-dy*a+dx*3,flow)
        }
    }
}

// Dimples rotate about the transverse axis, with foreshortening at the horizon.
internal fun Canvas.rollingBall(x:Float,y:Float,r:Float,phase:Double,heading:Float) {
    if(r<.4f) return
    if(r<4f) {
        drawCircle(x,y,r,paint(WHITE))
        return
    }
    drawCircle(x,y,r,paint(WHITE).apply {
        shader=RadialGradient(x-r*.37f,y-r*.43f,r*1.56f,intArrayOf(-1,0xffedf4ff.toInt(),0xff91a5b8.toInt()),
            floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
    })
    val dim=paint(0x58384b5a)
    val light=paint(0x99ffffff)
    withSave {
        translate(x,y)
        rotate(heading)
        for(i in -4..4) {
            val u=sin(i*.32)
            val ring=sqrt(1-u*u)
            val count=(ring*19).roundToInt().coerceAtLeast(4)
            for(j in 0 until count) {
                val theta=(j+.5*(i%2))*2*PI/count-phase
                val z=cos(theta)*ring
                if(z<.15) continue
                val cx=(u*r).toFloat()
                val cy=(sin(theta)*ring*r).toFloat()
                val d=(r*.09*sqrt(z)).toFloat()
                drawCircle(cx,cy+.35f*d,d,light)
                drawCircle(cx,cy,d,dim)
            }
        }
    }
}
