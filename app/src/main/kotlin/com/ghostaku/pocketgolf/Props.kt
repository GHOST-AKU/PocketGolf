package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import golf.*
import kotlin.math.*

/** Tree bases, crown ellipsoids and every solid face come from the shot scene. */
internal class Props(hole:Hole) {
    private val ordered=hole.scenery.objects.toMutableList()
    private val shadow=paint(0x45002b39)
    private val ink=paint(INK)
    private val edge=paint(0x760e312e,.55f)
    private val path=Path()
    private var bearing=Double.NaN
    private val centers=hole.scenery.buildings.flatMap { it.solids }.flatMap { it.faces }
        .associateWith { f -> f.points.reduce(V::plus)*(1.0/f.points.size) }
    private val shade=paint(0x66042d40)
    private val outlines=hole.scenery.buildings.flatMap { b ->
        b.solids.map { shadowHull(hole,it) }
    }
    private val under=ordered.filterIsInstance<Tree>().associateWith { o ->
        val h=o.height*.72
        hole.world(o.origin.copy(x=o.origin.x+h*.46,y=o.origin.y-h*.36,z=0.0))
    }

    fun draw(canvas:Canvas,camera:MapCamera,w:Float,h:Float,shadowsOnly:Boolean=false) {
        val m=camera.scale
        if(camera.heading!=bearing) {
            ordered.sortWith { p,q -> camera.forward(q.origin).compareTo(camera.forward(p.origin)) }
            bearing=camera.heading
        }
        // All shadows on the terrain precede all solids, even in a dense grove.
        if(shadowsOnly) {
            val soft=android.graphics.BlurMaskFilter(maxOf(.85f,m*.68f),android.graphics.BlurMaskFilter.Blur.NORMAL)
            shadow.maskFilter=soft
            shade.maskFilter=soft
        }
        if(outlines.isNotEmpty()) {
            path.rewind()
            for(outline in outlines) path.appendProjected(outline,camera)
            canvas.drawPath(path,shade)
        }
        for(o in ordered) {
            if(o !is Tree) continue
            val p=under.getValue(o)
            val r=o.span*m.toDouble()
            val x=camera.x(p)
            val y=camera.y(p)
            if(x+r<0 || x-r>w || y+r<0 || y-r>h) continue
            shadow.strokeWidth=1.6f*o.radius.toFloat()*m
            shadow.strokeCap=Paint.Cap.ROUND
            canvas.drawLine(camera.x(o.origin),camera.y(o.origin),x,y,shadow)
        }
        if(shadowsOnly) {
            // The same painters also draw the sharp overhead plan after a flyover.
            shadow.maskFilter=null
            shade.maskFilter=null
            return
        }
        for(o in ordered) {
            val x=camera.x(o.origin)
            val y=camera.y(o.origin)
            val pad=(o.span*m*1.5).toFloat()
            val height=when(o) { is Tree -> o.height; is Building -> o.height }
            if(x+pad<0 || x-pad>w || y+pad<0 || y-pad-(height*m*camera.sinPitch)>h) continue
            when(o) {
                is Tree -> tree(canvas,camera,o,x,y)
                is Building -> structure(canvas,camera,o)
            }
        }
    }

    private fun tree(c:Canvas,cam:MapCamera,tree:Tree,x:Float,y:Float) {
        val r=(tree.radius*cam.scale).toFloat()
        val cy=cam.y(tree.crown)
        val ry=hypot(r*cam.cosPitch,tree.crownHeight*cam.scale*cam.sinPitch).toFloat()
        if(y-cy>ry*.75f) {
            ink.color=0xff523528.toInt()
            ink.strokeWidth=(2*tree.trunk*cam.scale).toFloat()
            c.drawLine(x,y,x,cy,ink)
        }
        val pine=tree.species==Species.PINE
        val citrus=tree.species==Species.ORANGE
        val cypress=tree.species==Species.CYPRESS
        val dark=when {
            pine -> 0xff003f3d
            citrus -> 0xff087441
            cypress -> 0xff064937
            else -> 0xff005344
        }
        val light=when {
            citrus -> 0xff60ba1c
            pine -> 0xff008e68
            cypress -> 0xff00a25a
            else -> 0xff00a35f
        }
        ink.color=dark.toInt()
        c.drawOval(x-r,cy-ry,x+r,cy+ry,ink)
        if(r<1.3f) return
        ink.color=if(citrus) 0xff259331.toInt() else 0xff007c51.toInt()
        c.drawOval(x-r*.95f,cy-ry*.98f,x+r*.62f,cy+ry*.56f,ink)
        ink.color=light.toInt()
        if(pine && cam.sinPitch>.04) {
            val lift=(cam.sinPitch*r*.9).toFloat()
            val tip=cy-ry
            for(i in 0..1) {
                val a=r*(.79f-i*.3f)
                val b=ry*(.67f-i*.31f)
                val center=tip+b
                ink.color=if(i==0) 0xff007550.toInt() else light.toInt()
                c.drawOval(x-a,center-b,x+a,center+b,ink)
                path.rewind()
                path.moveTo(x-a,center)
                path.lineTo(x,tip-lift*.10f)
                path.lineTo(x+a,center)
                path.close()
                c.drawPath(path,ink)
            }
        } else c.drawOval(x-r*.80f,cy-ry*.87f,x+r*.12f,cy+ry*.06f,ink)
        if(citrus) {
            ink.color=0xffff9b12.toInt()
            c.drawCircle(x-r*.48f,cy+ry*.16f,r*.23f,ink)
            c.drawCircle(x+r*.27f,cy-ry*.45f,r*.24f,ink)
            ink.color=0xffffdc2b.toInt()
            c.drawCircle(x+r*.29f,cy+ry*.36f,r*.16f,ink)
        }
    }

    private fun structure(c:Canvas,cam:MapCamera,b:Building) {
        val faces=b.solids.flatMap { it.faces }.filter { (it.normal dot cam.toward)>1e-7 }
            .sortedBy { centers.getValue(it) dot cam.toward }
        for(face in faces) {
            val n=face.normal
            val sun=n.z*.62-n.x*.47+n.y*.37
            val color=when(face.material) {
                Material.PLASTER -> if(sun>0) 0xfffffdf3 else 0xffc8e0e5
                Material.TILE -> if(sun>.5) 0xffff4724 else if(sun>0) 0xfff22e21 else 0xffb51b28
                Material.GLASS -> if(sun>0) 0xff56ecff else 0xff163c55
                Material.SLATE -> if(sun>.3) 0xff335773 else 0xff1a3548
                Material.ROCK -> if(sun>.55) 0xff849396 else if(sun>0) 0xff405159 else 0xff253640
                Material.BLADE -> if(sun>0) 0xffffd762 else 0xfffff7cd
                Material.CANVAS -> if(n.x<0) 0xffd7fbff else 0xffffffff
                Material.HULL -> if(sun>.3) 0xffff5f26 else 0xffe51d17
                Material.BRASS -> 0xffffb100
                Material.TIMBER -> if(sun>0) 0xffb56235 else 0xff773725
            }
            path.project(face.points,cam)
            ink.color=color.toInt()
            c.drawPath(path,ink)
            if(face.material==Material.BLADE || face.material==Material.ROCK || face.material==Material.TILE)
                c.drawPath(path,edge)
            if(face.material==Material.PLASTER && n.y<-.98 && b.type!=Landmark.MILL && b.type!=Landmark.TOWER) {
                val windows=if(b.type==Landmark.CLUBHOUSE) 7 else 3
                val step=2*b.halfX/windows
                val y=b.origin.y-b.halfY
                ink.color=0xff153752.toInt()
                for(i in 0 until windows) {
                    val x=b.origin.x-b.halfX+(i+.5)*step
                    val mid=b.origin.z+b.height*.4
                    val top=cam.y(x,y,mid+b.height*.13)
                    val low=cam.y(x,y,mid-b.height*.13)
                    val x0=cam.x(x,y)
                    val half=(step*cam.scale*.27).toFloat()
                    c.drawRect(x0-half,top,x0+half,low,ink)
                }
            }
        }
        if(b.type==Landmark.MILL || b.type==Landmark.TOWER) {
            val hub=b.origin+if(b.type==Landmark.MILL) V(y=-b.halfY*.86,z=b.height*.58) else V(z=b.height*.98)
            ink.color=INK.toInt()
            c.drawCircle(cam.x(hub),cam.y(hub),cam.scale*1.9f,ink)
            ink.color=0xffffe323.toInt()
            c.drawCircle(cam.x(hub),cam.y(hub),cam.scale*1.05f,ink)
        }
    }
}

// Project solid vertices down-sun onto the local relief, then keep the
// silhouette of each convex part. A windmill casts its cross even in plan.
private fun shadowHull(hole:Hole,solid:Solid):List<V> {
    val vertices=solid.faces.flatMap { it.points }.distinct().map { v ->
        var rise=max(0.0,v.z-hole.height(v))
        repeat(3) {
            rise=max(0.0,v.z-hole.height(v.x+.64*rise,v.y-.65*rise))
        }
        hole.world(V(v.x+.64*rise,v.y-.65*rise))
    }.sortedWith(compareBy<V> { it.x }.thenBy { it.y })
    fun chain(points:List<V>):List<V> {
        val result=ArrayList<V>()
        for(v in points) {
            while(result.size>=2) {
                val a=result[result.size-2]
                val b=result.last()
                if(((b-a) cross (v-a)).z>0) break
                result.removeAt(result.lastIndex)
            }
            result+=v
        }
        return result.dropLast(1)
    }
    return chain(vertices)+chain(vertices.asReversed())
}
