package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import golf.*
import kotlin.math.*

/**
 * Height samples are world vertices, not a bitmap. The triangle mesh carries a
 * translucent sun/shade field over the vector turf. Intersect it with horizontal
 * planes to get the matching contour lines, also on older Canvas backends.
 */
internal class ReliefMesh(hole:Hole) {
    private val nx=66
    private val ny=ceil(nx*(hole.length+2*hole.margin)/(2*hole.width)).toInt()
    private val stride=nx+1
    private val size=stride*(ny+1)
    private val points=Array(size) { i ->
        val x=hole.width*(2.0*(i%stride)/nx-1)
        val y=(i/stride)*(hole.length+2*hole.margin)/ny-hole.margin
        V(x,y,hole.height(x,y))
    }
    private val xy=FloatArray(2*size)
    private val indices=ShortArray(nx*ny*6)
    private val shades=IntArray(size)
    private val ink=Paint()
    private val lines:List<V>
    private val screen:FloatArray

    init {
        val iso=mutableListOf<V>()
        val step=when {
            hole.length<50 -> .32
            hole.length<180 -> 1.0
            else -> 2.0
        }
        fun triangle(start:Int,a:Int,b:Int,c:Int) {
            indices[start]=a.toShort()
            indices[start+1]=b.toShort()
            indices[start+2]=c.toShort()
            val u=points[a]
            val v=points[b]
            val w=points[c]
            var z=ceil(minOf(u.z,v.z,w.z)/step)*step
            val top=maxOf(u.z,v.z,w.z)
            while(z<top) {
                fun cut(p:V,q:V) {
                    if((p.z<=z)!=(q.z<=z)) iso.add(p+(q-p)*((z-p.z)/(q.z-p.z)))
                }
                cut(u,v)
                cut(v,w)
                cut(w,u)
                z+=step
            }
        }
        for(j in 0..ny) for(i in 0..nx) {
            val k=j*stride+i
            val dx=points[if(i==nx) k else k+1]-points[if(i==0) k else k-1]
            val dy=points[if(j==ny) k else k+stride]-points[if(j==0) k else k-stride]
            val n=(dx cross dy).unit()
            val sunlight=(-n.x*.75+n.y*.66+(n.z-1)*1.4).coerceIn(-.55,.55)
            val alpha=(abs(sunlight)*166).roundToInt()
            shades[k]=(alpha shl 24) or if(sunlight>0) 0xfff68d else 0x00394c
            if(i<nx && j<ny) {
                val s=(j*nx+i)*6
                triangle(s,k,k+1,k+stride)
                triangle(s+3,k+stride,k+1,k+stride+1)
            }
        }
        lines=iso
        screen=FloatArray(2*lines.size)
    }

    fun draw(c:Canvas,cam:MapCamera) {
        if(cam.scale>42) return
        // drawVertices is accelerated on Android 10+. Older devices retain contours.
        if(!c.isHardwareAccelerated || Build.VERSION.SDK_INT>=29) {
            for(k in points.indices) {
                xy[k*2]=cam.x(points[k])
                xy[k*2+1]=cam.y(points[k])
            }
            ink.color=-1
            c.drawVertices(Canvas.VertexMode.TRIANGLES,xy.size,xy,0,null,0,
                shades,0,indices,0,indices.size,ink)
        }
        if(lines.isEmpty()) return
        for(k in lines.indices) {
            screen[k*2]=cam.x(lines[k])
            screen[k*2+1]=cam.y(lines[k])
        }
        ink.color=0x32155139
        ink.strokeWidth=.78f
        ink.isAntiAlias=true
        c.drawLines(screen,ink)
    }
}
