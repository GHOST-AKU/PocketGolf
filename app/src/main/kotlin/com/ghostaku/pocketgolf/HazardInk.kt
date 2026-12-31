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
internal class HazardInk(private val hole:Hole,private val overview:Boolean=false,sea:Long?=null) {
    private val fill=paint(WHITE)
    private val line=paint(WHITE,1f).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    private val openSea=hole.site==Site.CLIFF || hole.site==Site.SPIT
    private inner class Shape(val o:Oval,sand:Boolean) {
        val edge=Path().apply {
            fillType=Path.FillType.EVEN_ODD
            contour(o.outline)
            o.islet?.let { contour(it.bank.outline) }
        }
        val bounds=RectF().also { edge.computeBounds(it,true) }
        val paint=HazardMaterial.paint(hole.site,o,bounds,sand,overview)
        val span=min(o.rx,o.ry).toFloat()
        val masonry=o.style==Bank.QUAY || o.style==Bank.PAN
        val lip=when {
            sand -> min(.56f,span*.13f)
            masonry -> .68f
            else -> (span*.038f).coerceIn(.26f,1.12f)
        }
        val shimmer=Path()
        val marks=Path()
        val caustics=Path()
        val chips=Path()
        val shade=Path()
        val light=Path()

        // Tangents follow the actual playing edge. Reverse the normal at an
        // island so the wet margin always faces the water. Group into 3 paths.
        fun fringe(points:List<V>,side:Float,rng:Random,sand:Boolean) {
            for(i in 1 until points.size) {
                val p=points[i-1]
                val q=points[i]
                val dx=(q.x-p.x).toFloat()
                val dy=(q.y-p.y).toFloat()
                val len=hypot(dx,dy)
                if(len<.0001f) continue
                val tx=dx/len
                val ty=dy/len
                val nx=-ty*side
                val ny=tx*side
                val count=(len/(lip*1.24f)).roundToInt().coerceIn(1,6)
                val exposure=(nx*.75f-ny*.66f)
                for(k in 0 until count) {
                    val t=(k+rng.nextFloat())/count
                    val x=p.x.toFloat()+dx*t
                    val y=p.y.toFloat()+dy*t
                    val a=lip*(.21f+rng.nextFloat()*1.16f)
                    val b=lip*(.26f+rng.nextFloat()*.83f)
                    val dark=exposure+rng.nextFloat()*.78f>.4f
                    val band=if(dark) shade else light
                    band.moveTo(x-tx*a,y-ty*a)
                    band.quadTo(x+nx*b*1.8f,y+ny*b*1.8f,x+tx*a,y+ty*a)
                    band.close()
                    if(rng.nextFloat()<.53f) {
                        val r=b*(if(sand) .24f else .48f)
                        chips.addCircle(x-nx*b*.7f,y-ny*b*.7f,r,Path.Direction.CW)
                    }
                    // Broken, refracted light on the sunlit shelf. Keep the
                    // projected arcs attached to the bed as the camera pans.
                    if(!sand && !dark && rng.nextFloat()<.28f) {
                        val size=lip*(.5f+rng.nextFloat())
                        val depth=lip*(2f+rng.nextFloat()*5f)
                        val cx=x+nx*depth
                        val cy=y+ny*depth
                        caustics.moveTo(cx-size,cy+size*.42f)
                        caustics.quadTo(cx-size*.26f,cy+size*.24f,cx,cy)
                        caustics.quadTo(cx+size*.36f,cy+size*.1f,cx+size,cy+size*.54f)
                        caustics.moveTo(cx,cy)
                        caustics.quadTo(cx+size*.11f,cy-size*.38f,cx-size*.24f,cy-size*.6f)
                    }
                    if(!sand && !dark && rng.nextFloat()<.48f) {
                        val sx=x+nx*b*1.7f
                        val sy=y+ny*b*1.7f
                        shimmer.moveTo(sx-tx*a,sy-ty*a)
                        shimmer.quadTo(sx+nx*.45f*b,sy+ny*.45f*b,sx+tx*a,sy+ty*a)
                    }
                }
            }
        }
    }

    private val lakes=hole.lakes.mapIndexed { i,o ->
        Shape(o,false).apply {
            val rng=Random(hole.site.ordinal*1337+33+i)
            if(!overview && !masonry) {
                fringe(o.outline,1f,rng,false)
                o.islet?.let { fringe(it.bank.outline,-1f,rng,false) }
            }
            val unit=if(overview) span*.26f else (span*.079f).coerceIn(.48f,3.5f)
            val pitch=unit*.86f
            var y=bounds.top+pitch*.5f
            while(y<bounds.bottom) {
                var x=bounds.left+rng.nextFloat()*unit*2
                while(x<bounds.right) {
                    val length=unit*(.33f+rng.nextFloat()*1.9f)
                    val yy=y+rng.nextFloat()*pitch*.56f
                    val tail=yy+unit*(.12f*rng.nextFloat()-.06f)
                    val path=if(rng.nextFloat()<.24f) shimmer else marks
                    path.moveTo(x,yy)
                    path.quadTo(x+length*.55f,yy+unit*.08f,x+length,tail)
                    if(rng.nextFloat()<.28f) {
                        path.moveTo(x+length*.4f,tail+unit*.16f)
                        path.lineTo(x+length*1.16f,tail+unit*.16f)
                    }
                    x+=length+unit*(.55f+rng.nextFloat()*2.9f)
                }
                y+=pitch
            }
        }
    }
    private val traps=hole.traps.mapIndexed { i,o ->
        Shape(o,true).apply {
            if(!overview) {
                val rng=Random(1469*hole.site.ordinal+77+i)
                fringe(o.outline,1f,rng,true)
                val sign=if(o.bend<0) 1f else -1f
                val pitch=(span*.065f).coerceIn(.14f,.52f)
                var y=bounds.top-span*.65f
                while(y<bounds.bottom+span*.65f) {
                    marks.moveTo(bounds.left,y)
                    marks.cubicTo(bounds.left+bounds.width()*.35f,y+sign*span*.63f,
                        bounds.centerX(),y-sign*span*.5f,bounds.right,y+sign*span*.14f)
                    y+=pitch
                }
                repeat(320) {
                    val x=bounds.left+bounds.width()*rng.nextFloat()
                    val py=bounds.top+bounds.height()*rng.nextFloat()
                    shimmer.addCircle(x,py,pitch*(.025f+rng.nextFloat()*.09f),Path.Direction.CW)
                }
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
    private fun Shape.visible(clip:Rect)=bounds.right+2>=clip.left &&
        bounds.left-2<=clip.right && bounds.bottom+2>=clip.top && bounds.top-2<=clip.bottom

    private fun Canvas.ripples(s:Shape) {
        val width=if(overview) .92f else (s.span*.0054f).coerceIn(.046f,.23f)
        if(!overview && !s.masonry) stroke(s.caustics,0x62c9fff1,width*.74f)
        stroke(s.marks,0x52015075,width*1.4f)
        stroke(s.shimmer,0xacd1ffff,width*1.18f)
    }

    // Exposed bays continue beyond the playable edge into the decorative
    // ocean. Fade the depth field into open water before the far oval closes.
    private val offshore=if(openSea && sea!=null) lakes.map { s ->
        val sign=if(s.o.x<0) -1f else 1f
        val x=hole.width.toFloat()*sign
        Paint().apply {
            shader=android.graphics.LinearGradient(x*.52f,0f,x*1.05f,0f,
                sea.toInt() and 0xffffff,sea.toInt(),android.graphics.Shader.TileMode.CLAMP)
        }
    } else emptyList()

    fun bay(canvas:Canvas,ppm:Float,clip:Rect) {
        for(i in offshore.indices) {
            val s=lakes[i]
            if(!s.visible(clip)) continue
            canvas.drawPath(s.edge,s.paint)
            canvas.withClip(s.edge) {
                if(ppm*s.span>17) ripples(s)
                coat(s.shade,0xb3003347)
                coat(s.light,0xb8faffcd)
                drawRect(s.bounds,offshore[i])
            }
        }
    }

    private fun Canvas.sand(s:Shape,ppm:Float) {
        val lip=s.lip
        stroke(s.edge,0xff326330,lip*2.1f)
        drawPath(s.edge,s.paint)
        stroke(s.edge,0xff98562b,lip*.61f)
        coat(s.shade,0xcc733b21)
        coat(s.light,0xbafdf0ac)
        coat(s.chips,0xcc52652b)
        val pitch=(s.span*.065f).coerceIn(.14f,.52f)
        if(ppm*pitch<1.6f) return
        withClip(s.edge) {
            stroke(s.marks,0x40a46836,pitch*.21f)
            withTranslation(0f,-pitch*.26f) {
                stroke(s.marks,0x80fffdea,pitch*.19f)
            }
            if(ppm*pitch>3f) {
                coat(s.shimmer,0x86b67937)
                withTranslation(pitch*.38f,pitch*.32f) { coat(s.shimmer,0xc0fffce5) }
            }
        }
    }

    private fun Canvas.water(s:Shape,ppm:Float) {
        val lip=s.lip
        stroke(s.edge,if(s.masonry) 0xffdaaf75 else 0xff376932,lip*2.65f)
        stroke(s.edge,if(s.masonry) 0xff795747 else 0xff896238,lip*1.55f)
        drawPath(s.edge,s.paint)
        coat(s.chips,if(hole.site==Site.CLIFF) 0xff405355 else 0xd1ccad69)
        withClip(s.edge) {
            withTranslation(lip*.54f,-lip*.65f) { stroke(s.edge,0x92073141,lip*1.48f) }
            stroke(s.edge,0xa9fff7cb,lip*.54f)
            coat(s.shade,0xab00394a)
            coat(s.light,0xc0fff8cf)
            if(ppm*s.span>17) ripples(s)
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

    // Already in metres, exactly like the hole plan. Keep marks large enough
    // for the atlas without adding individual grains to the 18-hole view.
    fun overview(c:Canvas) = with(c) {
        for(s in lakes) {
            stroke(s.edge,0xff15745c,4.8f)
            drawPath(s.edge,s.paint)
            stroke(s.edge,0xff8af3d1,2.35f)
            withClip(s.edge) {
                if(s.o.style==Bank.PAN) {
                    for(i in -1..1) {
                        val x=(s.o.x+i*s.o.rx*.48).toFloat()
                        line.color=0xaaffffff.toInt()
                        line.strokeWidth=1.55f
                        drawLine(x,s.bounds.top,x,s.bounds.bottom,line)
                    }
                } else if(s.span>18) ripples(s)
            }
        }
        for(s in traps) {
            stroke(s.edge,0xffad702e,2.5f)
            drawPath(s.edge,s.paint)
        }
    }

    fun draw(canvas:Canvas,ppm:Float,atlas:Boolean,clip:Rect) = with(canvas) {
        for(s in traps) if(s.visible(clip)) sand(s,ppm)
        for(s in lakes) if((atlas || !openSea) && s.visible(clip)) water(s,ppm)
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
