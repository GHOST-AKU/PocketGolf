package com.ghostaku.pocketgolf

import android.graphics.*
import androidx.core.graphics.withSave
import golf.*
import kotlin.math.*

internal fun puttingScale(pixelsPerMetre:Float)=max(pixelsPerMetre,(3.8/BALL_RADIUS).toFloat())

// Geometry and slope samples are invariant under the pulse and aim gestures.
internal class GreenOverlay(private val hole:Hole) {
    private val edges=listOf(hole.green)+hole.traps+hole.lakes.filter { it.islet==null }
    private val elevated by lazy(LazyThreadSafetyMode.NONE) { edges.map { it.outline.map(hole::world) } }
    private val masks=Array(edges.size) { Path() }
    private val major=Path()
    private val minor=Path()
    private val grid=paint(0xff15573f,.8f)
    private val flow=paint(0xff15844d,1.4f).apply { strokeCap=Paint.Cap.ROUND }
    private var arrows=FloatArray(256*5)
    private var strokes=FloatArray(256*8)
    private var count=0
    // The sample lattice is anchored at the pin. Reuse the gradient even
    // while orbiting or zooming, until the spacing changes.
    private var pitch=0.0
    private var radius=0
    private var slopes=arrayOfNulls<V>(0)
    private var camera:MapCamera?=null
    private var width=0f
    private var height=0f

    private fun project(cam:MapCamera,w:Float,h:Float) {
        camera=cam
        width=w
        height=h
        count=0
        major.rewind()
        minor.rewind()
        val flat=cam.pitch==0.0
        for(i in masks.indices) masks[i].project(if(flat) edges[i].outline else elevated[i],cam)
        val ppm=cam.scale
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
        if(pitch!=spacing || radius<max(n,m)) {
            pitch=spacing
            radius=max(n,m)+4
            slopes=arrayOfNulls(4*radius*radius)
        }
        for(axis in 0..1) {
            val steps=if(axis==0) m else n
            val bands=if(axis==0) n else m
            for(i in -bands..bands) {
                val line=if(i%5==0) major else minor
                // A straight line in plan needs two points, not a height sample per cell.
                for(j in -steps..steps step (if(flat) max(1,steps*2) else 1)) {
                    val x=(if(axis==0) i else j)*spacing
                    val y=hole.length+(if(axis==0) j else i)*spacing
                    val z=if(flat) 0.0 else hole.height(x,y)
                    if(j==-steps) line.moveTo(cam.x(x,y,z),cam.y(x,y,z))
                    else line.lineTo(cam.x(x,y,z),cam.y(x,y,z))
                }
            }
        }
        for(i in -n until n) for(j in -m until m) {
            if((i+j)%2!=0) continue
            val px=(i+.5)*spacing
            val py=hole.length+(j+.5)*spacing
            val z=if(flat) 0.0 else hole.height(px,py)
            val x=cam.x(px,py,z)
            if(x !in -12f..w+12) continue
            val y=cam.y(px,py,z)
            if(y !in h*.2f..h*.84f) continue
            val cell=(i+radius)*2*radius+(j+radius)
            val slope=slopes[cell] ?: hole.slopeAt(V(px,py)).also { slopes[cell]=it }
            val gradient=slope.length()
            if(gradient<.0005) continue
            val q=V(px,py,z)+slope.unit().copy(z=-gradient)
            val vx=cam.x(q)-x
            val vy=cam.y(q)-y
            val len=hypot(vx,vy).coerceAtLeast(.01f)
            if(count*5==arrows.size) {
                arrows=arrows.copyOf(arrows.size*2)
                strokes=FloatArray(strokes.size*2)
            }
            val k=count++*5
            arrows[k]=x
            arrows[k+1]=y
            arrows[k+2]=vx/len
            arrows[k+3]=vy/len
            arrows[k+4]=(gradient*400).toFloat().coerceIn(2f,7f)
        }
    }

    fun draw(c:Canvas,cam:MapCamera,w:Float,h:Float,pulse:Float) {
        if(cam.scale<=10f) return
        val pin=hole.world(hole.cup)
        if(cam.x(pin) !in -w..w*2 || cam.y(pin) !in -h..h*2) return
        if(cam!=camera || w!=width || h!=height) project(cam,w,h)
        val alpha=((cam.scale-10)/15).coerceIn(0f,1f)
        c.withSave {
            clipPath(masks[0])
            for(i in 1 until masks.size) clipOutPath(masks[i])
            grid.alpha=(32*alpha).toInt()
            drawPath(minor,grid)
            grid.alpha=(65*alpha).toInt()
            drawPath(major,grid)
            flow.alpha=(alpha*(65+50*sin(PI*pulse))).toInt()
            for(i in 0 until count) {
                val k=i*5
                val dx=arrows[k+2]
                val dy=arrows[k+3]
                val a=arrows[k+4]
                val drift=(pulse-.5f)*a*2.5f
                val x=arrows[k]+dx*drift
                val y=arrows[k+1]+dy*drift
                val j=i*8
                strokes[j]=x
                strokes[j+1]=y
                strokes[j+2]=x-dx*a+dy*3
                strokes[j+3]=y-dy*a-dx*3
                strokes[j+4]=x
                strokes[j+5]=y
                strokes[j+6]=x-dx*a-dy*3
                strokes[j+7]=y-dy*a+dx*3
            }
            if(count>0) drawLines(strokes,0,count*8,flow)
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
