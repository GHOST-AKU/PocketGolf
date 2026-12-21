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

// North is +Y in course space. Only the static landscape is rasterised.
class Terrain private constructor(val bitmap:Bitmap,val bounds:RectF) {
    companion object {
        fun render(h:Hole):Terrain {
            val unit = h.length/360
            val span = (h.length*.80).toFloat()
            val top = (-h.length*1.30).toFloat()
            val bounds = RectF(-span,top,span,(h.length*.30).toFloat())
            val b = androidx.core.graphics.createBitmap(1800,1800)
            val c = Canvas(b)
            val scale = b.width/bounds.width()
            c.scale(scale,scale)
            c.translate(-bounds.left,-bounds.top)
            c.scale(1f,-1f)
            val u = unit.toFloat()
            c.drawColor(0xff00ac68.toInt())
            val w = h.width.toFloat()
            val end = (h.length+h.margin).toFloat()
            c.drawRect(-w,-h.margin.toFloat(),w,end,paint(0xff19d579))
            val forest = paint(0xff0bc36e)
            for (side in listOf(-1,1)) {
                for (i in 0..16) {
                    val y = h.length * i / 16
                    val cut=h.fairway(y)
                    val x=(cut.center+side*(cut.half+unit*(67+13*sin(i*1.56)))).toFloat()
                    c.drawCircle(x,y.toFloat(),39*u,forest)
                }
            }
            val turf = Path()
            for (side in listOf(-1,1)) for (i in 0..200) {
                val t = (if (side==-1) i else 200-i)/200.0
                val y = h.cuts.first().y*(1-t)+h.cuts.last().y*t
                val cut = h.fairway(y)
                val x = (cut.center+side*cut.half).toFloat()
                if (turf.isEmpty) turf.moveTo(x,y.toFloat()) else turf.lineTo(x,y.toFloat())
            }
            turf.close()
            c.drawPath(turf,paint(0xff77ee37,8*u))
            c.drawPath(turf,paint(0xffa2f63e))
            c.withClip(turf) {
                rotate(if (h.par==4) -26f else 26f)
                val stripe = paint(0xffb7fb48)
                val width = if (h.par==3) 50*u else 29*u
                for (i in -20..25) drawRect(-500*u,i*width,500*u,i*width+width*.5f,stripe)
            }
            val random = kotlin.random.Random(h.par+71)
            repeat(if (h.par==3) 160 else 340) {
                val p = V(random.nextDouble(-.75,.75)*h.length,random.nextDouble(-.17,1.17)*h.length)
                // Leave quiet areas between the groves.
                if (h.par!=3 && sin(p.x/unit*.062)+sin(p.y/unit*.079)<-.35) return@repeat
                if (h.lie(p) !in listOf(Lie.ROUGH,Lie.OUT)) return@repeat
                val r = (if (h.par==3) 8f else 4f)*u*(.75f+random.nextFloat())
                if ((p-h.cup).length()<h.green.rx+r || abs(p.x-h.fairway(p.y).center)<h.fairway(p.y).half+r*1.3) return@repeat
                c.withTranslation(p.x.toFloat(),p.y.toFloat()) {
                    drawLine(0f,0f,r*.8f,-r*1.3f,paint(0x45004234,2*r).apply { strokeCap=Paint.Cap.ROUND })
                    drawCircle(0f,0f,r,paint(0xff005638))
                    drawArc(-r,-r,r,r,30f,180f,true,paint(if (random.nextBoolean()) 0xff008954 else 0xff039a54))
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
            val teeX = min(6.0,h.width*.17).toFloat()
            val teeY = min(4.0,h.length*.06).toFloat()
            c.drawRoundRect(-teeX,-teeY,teeX,teeY,2*u,2*u,paint(0xff7ce346))
            for (sign in listOf(-1,1)) {
                c.drawCircle(teeX*.8f*sign,0f,2.1f*u,paint(WHITE))
                for (i in -4..40) c.drawCircle(sign*w,10*i*u,1.25f*u,paint(WHITE))
            }
            return Terrain(b,bounds)
        }
    }
}
