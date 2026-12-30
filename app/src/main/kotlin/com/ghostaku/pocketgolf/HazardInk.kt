package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import golf.*
import kotlin.math.*
import kotlin.random.Random

internal fun Path.contour(points:List<V>) {
    moveTo(points.first().x.toFloat(),points.first().y.toFloat())
    for(i in 1 until points.size) lineTo(points[i].x.toFloat(),points[i].y.toFloat())
    close()
}

/** Vector surface artwork in world metres. The plan and the 3D diffuse atlas
 * both draw these exact paths. Never shrink a concave shoreline about its centre. */
internal class HazardInk(private val hole:Hole) {
    private val fill=paint(WHITE)
    private val line=paint(WHITE,1f).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    private class Shape(val o:Oval) {
        val edge=Path().apply {
            fillType=Path.FillType.EVEN_ODD
            contour(o.outline)
            o.islet?.let { contour(it.bank.outline) }
        }
        val bounds=RectF(o.x.toFloat(),o.y.toFloat(),o.x.toFloat(),o.y.toFloat()).apply {
            for(p in o.outline) union(p.x.toFloat(),p.y.toFloat())
        }
        val span=min(o.rx,o.ry).toFloat()
        val shimmer=Path()
        val marks=Path()
    }
    private val lakes=hole.lakes.mapIndexed { i,o ->
        Shape(o).apply {
            val rng=Random(hole.site.ordinal*1337+33+i)
            val unit=(span*.092f).coerceIn(.54f,4.8f)
            val pitch=unit*.84f
            var y=bounds.top+pitch*.5f
            // Broken wind streaks are clipped against the real lake and island.
            while(y<bounds.bottom) {
                var x=bounds.left+rng.nextFloat()*unit*2
                while(x<bounds.right) {
                    val length=unit*(.47f+rng.nextFloat()*2.15f)
                    val yy=y+rng.nextFloat()*pitch*.35f
                    val tail=yy+unit*(.10f*rng.nextFloat()-.05f)
                    val path=if(rng.nextFloat()<.22f) shimmer else marks
                    path.moveTo(x,yy)
                    path.quadTo(x+length*.55f,yy+unit*.08f,x+length,tail)
                    if(rng.nextFloat()<.21f) {
                        path.moveTo(x+length*.4f,tail+unit*.16f)
                        path.lineTo(x+length*1.22f,tail+unit*.16f)
                    }
                    x+=length+unit*(.85f+rng.nextFloat()*3.4f)
                }
                y+=pitch
            }
        }
    }
    private val traps=hole.traps.map { o ->
        Shape(o).apply {
            val sign=if(o.bend<0) 1f else -1f
            val pitch=max(.24f,span*.105f)
            var y=bounds.top-bounds.height()*.48f
            // A rake follows the long axis instead of scattering large pebbles.
            while(y<bounds.bottom+bounds.height()*.48f) {
                marks.moveTo(bounds.left,y)
                marks.cubicTo(bounds.left+bounds.width()*.35f,y+sign*span*.63f,
                    bounds.centerX(),y-sign*span*.5f,bounds.right,y+sign*span*.14f)
                y+=pitch
            }
        }
    }

    private fun Canvas.coat(path:Path,color:Long) {
        fill.color=color.toInt()
        drawPath(path,fill)
    }
    private fun Canvas.stroke(path:Path,color:Long,width:Float) {
        line.color=color.toInt()
        line.strokeWidth=width
        drawPath(path,line)
    }

    private fun Shape.visible(clip:Rect,pad:Float)=bounds.right+pad>=clip.left &&
        bounds.left-pad<=clip.right && bounds.bottom+pad>=clip.top && bounds.top-pad<=clip.bottom

    private fun Canvas.ripples(s:Shape) {
        val width=(s.span*.0054f).coerceIn(.053f,.24f)
        stroke(s.marks,0x4811ccef,width)
        stroke(s.shimmer,0x9ccaffff,width*1.22f)
    }

    private val openSea=hole.site==Site.CLIFF || hole.site==Site.SPIT
    fun bay(canvas:Canvas,ppm:Float,clip:Rect) {
        if(!openSea) return
        for(s in lakes) if(ppm*s.span>17 && s.visible(clip,0f)) {
            canvas.withClip(s.edge) { ripples(s) }
        }
    }

    fun draw(canvas:Canvas,ppm:Float,atlas:Boolean,clip:Rect) = with(canvas) {
        for(s in traps) {
            if(!s.visible(clip,1f)) continue
            val lip=min(.87f,s.span*.21f)
            stroke(s.edge,0xaa236833,lip*.62f)
            coat(s.edge,0xffffe5a2)
            withClip(s.edge) {
                stroke(s.edge,0x62edac56,lip*2.8f)
                withTranslation(-lip*.48f,lip*.62f) {
                    stroke(s.edge,0x949b592e,lip*1.26f)
                }
                stroke(s.edge,0xffbf833c,lip*.45f)
                if(atlas || s.span*ppm>13) stroke(s.marks,0x51c78845,max(.04f,s.span*.031f))
            }
        }
        for(s in lakes) {
            if(!s.visible(clip,1.5f)) continue
            // These two open bays form the coast itself. Do not close them
            // with an oval in the sea. Keep the full lake for the 3D atlas.
            if(!atlas && openSea) continue
            val masonry=s.o.style==Bank.QUAY || s.o.style==Bank.PAN
            val lip=if(masonry) .74f else min(s.span*.06f,1.25f)
            val shallow=if(masonry) 2.85f else (s.span*.29f).coerceIn(1.4f,13f)
            stroke(s.edge,if(masonry) 0xffffd492 else 0xff16724c,2*lip)
            coat(s.edge,when {
                s.o.style==Bank.PAN -> 0xff20bbd2
                hole.site==Site.MIRROR -> 0xff0b89cb
                hole.site==Site.ISLE -> 0xff097bda
                else -> 0xff078bd9
            })
            withClip(s.edge) {
                // A coast-parallel band of shallow water. The island has its
                // own inside coast, so the water never floods the island apron.
                for(i in 7 downTo 1) stroke(s.edge,0x3420eddb,2*shallow*i/7)
                stroke(s.edge,0x947cfff0,lip*1.5f)
                withTranslation(-lip*.48f,lip*.83f) {
                    stroke(s.edge,0x6b005175,lip*1.38f)
                }
                if(atlas || ppm*s.span>17) ripples(s)
                if(s.o.style==Bank.PAN) {
                    line.color=0xbbf3ffff.toInt()
                    line.strokeWidth=.62f
                    for(i in -1..1) {
                        val x=(s.o.x+i*s.o.rx*.48).toFloat()
                        drawLine(x,s.bounds.top,x,s.bounds.bottom,line)
                    }
                }
            }
        }
        if(!atlas) hole.island?.let { island ->
            val x=island.approach.x.toFloat()
            val end=island.landing.x.toFloat()
            val w=island.halfWidth.toFloat()
            val y=island.landing.y.toFloat()
            val dx=(end-x)/26
            fill.color=0x5a023744
            drawRect(x+.6f,y-w-.8f,end+.6f,y+w-.8f,fill)
            fill.color=0xff754424.toInt()
            drawRect(x,y-w,end,y+w,fill)
            for(i in 0..25) {
                fill.color=if(i%3==1) 0xffefb769.toInt() else 0xffffd58a.toInt()
                drawRect(x+i*dx+.045f,y-w+.11f,x+(i+1)*dx-.045f,y+w-.11f,fill)
            }
        }
    }
}
