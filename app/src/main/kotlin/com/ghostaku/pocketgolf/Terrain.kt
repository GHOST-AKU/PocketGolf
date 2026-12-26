package com.ghostaku.pocketgolf

import android.graphics.*
import golf.*
import androidx.core.graphics.PathParser
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.*

internal fun path(d: String): Path = PathParser.createPathFromPathData(d)
internal fun paint(c: Long, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = c.toInt()
    if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke }
}

internal const val INK = 0xff101410
internal const val PAPER = 0xfff7f8f2
internal const val WHITE = 0xffffffff
internal const val BLUE = 0xff154dff
internal const val RED = 0xffff3c14
internal const val LOCK = 0xff3af67a
internal const val LIME = 0xffd6ff49

// Cache drawing commands, never the pixels of a whole hole. Replay at the
// destination canvas transform, including fractional zoom and rotation.
class Terrain private constructor(private val picture:Picture,private val bounds:RectF) {
    fun draw(canvas:Canvas) {
        val checkpoint=canvas.save()
        try {
            canvas.translate(bounds.left,bounds.top)
            canvas.scale(1f/UNITS,1f/UNITS)
            picture.draw(canvas)
        } finally { canvas.restoreToCount(checkpoint) }
    }

    companion object {
        private const val UNITS=8f
        fun render(h:Hole):Terrain {
            val unit = (h.length/360).coerceIn(.15,1.0)
            val span = max(h.width+2,h.length*.80).toFloat()
            val pad = max(h.margin+2,h.length*.30).toFloat()
            val bounds = RectF(-span,-h.length.toFloat()-pad,span,pad)
            val commands=Picture()
            val c=commands.beginRecording(ceil(bounds.width()*UNITS).toInt(),ceil(bounds.height()*UNITS).toInt())
            c.scale(UNITS,UNITS)
            c.translate(-bounds.left,-bounds.top)
            c.scale(1f,-1f)
            val u = unit.toFloat()
            val index=Bay.holes.indexOf(h)
            val biome=when(index) { in 0..3 -> 0; in 4..8 -> 1; in 9..13 -> 2; else -> 3 }
            val edge=longArrayOf(0xff00ac68,0xff007a52,0xffe6c376,0xff0896cc)[biome]
            val fringe=longArrayOf(0xff19d579,0xff11bf6b,0xff65d783,0xff09be8c)[biome]
            c.drawColor(edge.toInt())
            val w = h.width.toFloat()
            val end = (h.length+h.margin).toFloat()
            c.drawRect(-w,-h.margin.toFloat(),w,end,paint(fringe))
            if(biome>=2) {
                val shore=paint(if(biome==2) 0xfff7e399 else 0xff334252)
                val beach=paint(if(biome==2) 0xfffff5cb else 0xff72eaff,1.5f)
                for(sign in listOf(-1,1)) {
                    val outline=Path()
                    for(i in -15..122) {
                        val y=i*h.length.toFloat()/100
                        val x=sign*(w+5+4*sin(y*.18f)+3*cos(y*.27f))
                        if(outline.isEmpty) outline.moveTo(x,y) else outline.lineTo(x,y)
                    }
                    c.drawPath(outline,beach)
                    outline.lineTo(sign*(w-1),end+100)
                    outline.lineTo(sign*(w-1),-100f)
                    outline.close()
                    c.drawPath(outline,shore)
                }
            }
            val forest = paint(longArrayOf(0xff0bc36e,0xff00985c,0xffb9dc62,0xff02a581)[biome])
            for (side in listOf(-1,1)) {
                for (i in 0..16) {
                    val y = h.length * i / 16
                    val cut=h.fairway(y)
                    val x=(cut.center+side*(cut.half+unit*(67+13*sin(i*1.56)))).toFloat()
                    c.drawCircle(x,y.toFloat(),39*u,forest)
                }
            }
            val turf = Path()
            for (side in listOf(-1,1)) {
                val stations=if(side<0) h.cuts else h.cuts.asReversed()
                fun x(cut:Cut)=(cut.center+side*cut.half).toFloat()
                val first=stations.first()
                if(side<0) turf.moveTo(x(first),first.y.toFloat())
                else turf.lineTo(x(first),first.y.toFloat())
                for((a,b) in stations.zipWithNext()) {
                    val dy=((b.y-a.y)/3).toFloat()
                    turf.cubicTo(x(a),a.y.toFloat()+dy,x(b),b.y.toFloat()-dy,x(b),b.y.toFloat())
                }
            }
            turf.close()
            c.drawPath(turf,paint(0xff77ee37,8*u))
            c.drawPath(turf,paint(0xffa2f63e))
            c.withClip(turf) {
                rotate(if (h.par==4) -26f else 26f)
                val stripe = paint(0xffb7fb48)
                val width = if (h.length<50) 4f else 14f
                for (i in -28..55) drawRect(-800f,i*width,800f,i*width+width*.5f,stripe)
            }
            val random = kotlin.random.Random(h.name.hashCode())
            repeat((h.length*h.length*(if(biome==1) .006 else .0021)).toInt().coerceIn(20,1500)) {
                val p = V(random.nextDouble(-.75,.75)*h.length,random.nextDouble(-.17,1.17)*h.length)
                // Leave quiet areas between the groves.
                if (h.par!=3 && sin(p.x/unit*.062)+sin(p.y/unit*.079)<-.35) return@repeat
                if (h.lie(p) !in listOf(Lie.ROUGH,Lie.OUT)) return@repeat
                val r = (if (biome==1) 3.6f else 2.8f)*(.75f+random.nextFloat()*.6f)
                if ((p-h.cup).length()<h.green.rx+r || abs(p.x-h.fairway(p.y).center)<h.fairway(p.y).half+r*1.3) return@repeat
                c.withTranslation(p.x.toFloat(),p.y.toFloat()) {
                    drawLine(0f,0f,r*.8f,-r*1.3f,paint(0x45004234,2*r).apply { strokeCap=Paint.Cap.ROUND })
                    when(biome) {
                        1 -> {
                            drawCircle(0f,0f,r,paint(0xff00483c))
                            drawCircle(-.12f*r,.12f*r,.72f*r,paint(0xff02644b))
                            drawCircle(-.21f*r,.18f*r,.40f*r,paint(0xff038556))
                        }
                        2 -> {
                            drawCircle(0f,0f,r,paint(0xfff3e7a8))
                            drawArc(-r,-r,r,r,32f,160f,true,paint(0xffefcb6f))
                        }
                        3 -> {
                            drawRect(-r,-.6f*r,r,.6f*r,paint(0xff284b58))
                            drawRect(-r,0f,.7f*r,.6f*r,paint(0xff88a5a3))
                        }
                        else -> {
                            drawCircle(0f,0f,r,paint(0xff005638))
                            drawArc(-r,-r,r,r,30f,180f,true,paint(if(random.nextBoolean()) 0xff008954 else 0xff039a54))
                        }
                    }
                }
            }
            fun Oval.shape()=Path().apply {
                moveTo(outline[0].x.toFloat(),outline[0].y.toFloat())
                for (p in outline) lineTo(p.x.toFloat(),p.y.toFloat())
                close()
            }
            val green=h.green.shape()
            c.drawPath(green,paint(0xff80eb32,8*u))
            c.drawPath(green,paint(LIME))
            for (o in h.lakes+h.traps) {
                val lake=o in h.lakes
                val path=o.shape()
                c.drawPath(path,paint(0xff0b9054,5*u))
                c.drawPath(path,paint(if (lake) 0xff00bcff else 0xffffb037))
                c.withClip(path) {
                    translate(2*u,-4*u)
                    drawPath(path,paint(if (lake) 0xff126aff else 0xffffed9e))
                    repeat(if (lake) 90 else 30) {
                        val x=(o.x+random.nextDouble(-o.rx,o.rx)).toFloat()
                        val y=(o.y+random.nextDouble(-o.ry,o.ry)).toFloat()
                        if (lake) drawLine(x,y,x+(3+random.nextFloat()*12)*u,y,paint(0x70d5ffff,u))
                        else drawCircle(x,y,.47f*u,paint(0x65e3880c))
                    }
                }
            }
            c.landmark(h)
            val teeX = min(6.0,h.width*.17).toFloat()
            val teeY = min(4.0,h.length*.06).toFloat()
            c.drawRoundRect(-teeX,-teeY,teeX,teeY,2*u,2*u,paint(0xff7ce346))
            for (sign in listOf(-1,1)) {
                c.drawCircle(teeX*.8f*sign,0f,2.1f*u,paint(WHITE))
                for (i in -4..40) c.drawCircle(sign*w,10*i*u,1.25f*u,paint(WHITE))
            }
            commands.endRecording()
            return Terrain(commands,bounds)
        }
    }
}


// Landmarks use metres and remain fixed when the camera moves.
private fun Canvas.landmark(h:Hole) {
    val red=paint(RED)
    val snow=paint(WHITE)
    val ink=paint(INK)
    when(h.name) {
        "风车丘" -> withTranslation(48f,246f) {
            drawCircle(0f,0f,11f,ink)
            drawCircle(0f,0f,9f,red)
            rotate(28f)
            repeat(4) {
                drawRect(-.9f,0f,.9f,22f,ink)
                drawRect(-.6f,5f,4.7f,22f,snow)
                rotate(90f)
            }
            drawCircle(0f,0f,3.4f,ink)
        }
        "灯塔岬" -> withTranslation(46f,238f) {
            drawCircle(0f,0f,15f,paint(0xffffe9a2))
            drawLine(0f,0f,17f,-22f,paint(0x46032f39,12f))
            for(i in 0..4) drawCircle(0f,0f,11f-2*i,if(i%2==0) red else snow)
            drawCircle(0f,0f,1.7f,ink)
        }
        "归航","暮港" -> withTranslation(-83f,h.length.toFloat()+9f) {
            drawRect(-20f,-12f,20f,12f,snow)
            drawRect(-18f,-9f,18f,9f,ink)
            drawRect(-18f,0f,18f,9f,red)
            drawRect(-7f,-13f,7f,-6f,snow)
            for(i in -2..2) drawRect(i*6f-1.5f,-6f,i*6f+1.5f,-3f,snow)
        }
    }
}
