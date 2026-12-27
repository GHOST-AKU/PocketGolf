package com.ghostaku.pocketgolf

import android.graphics.*
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.*

internal fun puttingScale(pixelsPerMetre:Float)=max(pixelsPerMetre,(3.8/BALL_RADIUS).toFloat())

// The mesh is anchored in metres to the cup. Its arrows sample the same slope
// function as the integrator, so the player can read a break before the putt.
internal fun Canvas.greenMesh(hole:Hole, cam:MapCamera,w:Float,h:Float,pulse:Float) {
    val px=cam.x(hole.world(hole.cup))
    val py=cam.y(hole.world(hole.cup))
    val ppm=cam.scale
    if(ppm<10f || px !in -w..w*2 || py !in -h..h*2) return
    val alpha=((ppm-10)/15).coerceIn(0f,1f)
    withSave {
        fun shape(o:Oval)=Path().apply { project(o.outline.map(hole::world),cam) }
        clipPath(shape(hole.green))
        for(trap in hole.traps) clipOutPath(shape(trap))
        for(lake in hole.lakes) if(lake.islet==null) clipOutPath(shape(lake))
        val spacing=when {
            ppm>=650 -> .1
            ppm>=280 -> .2
            ppm>=130 -> .5
            ppm>=33 -> 1.0
            else -> 2.0
        }
        val reach=1.4*h/(spacing*ppm*cam.cosPitch)
        val n=ceil(min(hole.green.rx*1.6/spacing,reach)).toInt()
        val m=ceil(min(hole.green.ry*1.6/spacing,reach)).toInt()
        val ink=paint(0xff15573f,.8f)
        val line=Path()
        for(axis in 0..1) {
            val steps=if(axis==0) m else n
            val bands=if(axis==0) n else m
            for(i in -bands..bands) {
                ink.alpha=((if(i%5==0) 65 else 32)*alpha).toInt()
                line.rewind()
                for(j in -steps..steps) {
                    val x=(if(axis==0) i else j)*spacing
                    val y=hole.length+(if(axis==0) j else i)*spacing
                    val z=if(cam.pitch==0.0) 0.0 else hole.height(x,y)
                    if(j==-steps) line.moveTo(cam.x(x,y,z),cam.y(x,y,z))
                    else line.lineTo(cam.x(x,y,z),cam.y(x,y,z))
                }
                drawPath(line,ink)
            }
        }
        val flow=paint(0xff15844d,1.4f).apply { strokeCap=Paint.Cap.ROUND }
        flow.alpha=(alpha*(65+50*sin(PI*pulse))).toInt()
        for (i in -n until n) for(j in -m until m) {
            if((i+j)%2!=0) continue
            val p=V((i+.5)*spacing,hole.length+(j+.5)*spacing)
            val world=hole.world(p)
            val x=cam.x(world)
            if(x !in -12f..w+12) continue
            val y=cam.y(world)
            if(y !in h*.2f..h*.84f) continue
            val slope=hole.slopeAt(p)
            if(slope.length()<.0005) continue
            val q=world+slope.unit().copy(z=-slope.length())
            val len=hypot(cam.x(q)-x,cam.y(q)-y).coerceAtLeast(.01f)
            val dx=(cam.x(q)-x)/len
            val dy=(cam.y(q)-y)/len
            val a=(slope.length()*400).toFloat().coerceIn(2f,7f)
            val drift=(pulse-.5f)*a*2.5f
            val tx=x+dx*drift
            val ty=y+dy*drift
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
