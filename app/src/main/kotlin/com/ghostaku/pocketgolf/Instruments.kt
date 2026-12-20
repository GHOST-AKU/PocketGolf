package com.ghostaku.pocketgolf

import android.graphics.*
import golf.*
import kotlin.math.*

private fun Canvas.shadow(x: Float, y: Float, r: Float, color: Long) {
    drawCircle(x,y,r,paint(color).apply {
        shader = RadialGradient(x,y,r,color.toInt(),color.toInt() and 0x00ffffff,Shader.TileMode.CLAMP)
    })
}

private val ballSprite by lazy {
    val b = androidx.core.graphics.createBitmap(360,360)
    Canvas(b).apply {
        translate(180f,180f)
        scale(3.5f,3.5f)
        drawBall()
    }
    b
}
private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

internal fun Canvas.ball(x: Float, y: Float, radius: Float) {
    val half = radius * (180f / 105f)
    if (radius > 0f) drawBitmap(ballSprite,null,RectF(x-half,y-half,x+half,y+half),smooth)
}

private fun Canvas.drawBall() {
    save()
    shadow(2f,9f,39f,0x78071312)
    drawCircle(0f,0f,30f,paint(WHITE).apply {
        shader = RadialGradient(-10f,-12f,46f,
            intArrayOf(-1,0xfff7fbff.toInt(),0xffc2d1da.toInt(),0xff879ba6.toInt()),
            floatArrayOf(0f,0.43f,0.81f,1f),Shader.TileMode.CLAMP)
    })
    run {
        val shine = paint(0xbaffffff)
        val shade = paint(0x47728590)
        for (i in 0..6) {
            val n = if (i == 0) 1 else i*5+2
            val a = i * 0.235
            for (j in 0 until n) {
                save()
                rotate((360f*(j+0.37f*i)/n))
                translate(0f,(29.5*sin(a)).toFloat())
                scale(1f,cos(a).toFloat())
                rotate(-360f*(j+0.37f*i)/n)
                drawCircle(0f,0.55f,2.32f,shine)
                drawCircle(0f,0f,2.24f,shade)
                drawCircle(0.45f,0.62f,1.9f,paint(0x60ffffff))
                restore()
            }
        }
    }
    restore()
}

private fun Canvas.pin(x: Float,y: Float, putt: Boolean, phase: Float) {
    save()
    translate(x,y)
    drawCircle(0f,0f,21f,paint(0x99ffffff,1.35f))
    drawCircle(0f,0f,21f+phase*19f,paint(WHITE,1.5f).apply { alpha = ((1-phase)*220).toInt() })
    if (!putt) {
        drawPath(path("M0 0 L31 12 L49 11 L27 8 Z"),paint(0x36405e14))
        drawOval(-8f,-4f,8f,4f,paint(INK))
        drawLine(0f,0f,0f,-55f,paint(INK,2.6f))
        drawPath(path("M1 -55 L40 -43 L1 -31Z"),paint(RED))
    } else {
        drawCircle(0f,0f,14f,paint(WHITE))
        drawCircle(0f,0f,12f,paint(INK))
    }
    restore()
}

private fun Canvas.ticks(x: Float,y: Float,r: Float,count: Int,alpha: Int,full: Boolean) {
    val marks = paint(INK,1f)
    save()
    translate(x,y)
    for (i in 0 until count) {
        val major = i%5 == 0
        val distance = min(i,count-i)
        if (full || distance <= count/4) {
            marks.alpha = (if (major) alpha else alpha*0.56).toInt()
            marks.strokeWidth = if (major) 1.5f else 0.85f
            drawLine(0f,-r,0f,-r + if (major) 10f else 5f,marks)
        }
        rotate(360f/count)
    }
    restore()
}

private fun Canvas.sight(x: Float,y: Float,aim: Float,pulse: Float,zoom: Float) {
    save()
    translate(x,y)
    rotate(aim)
    drawCircle(0f,2f,48f,paint(0x19253f10))
    drawCircle(0f,0f,48f,paint(0x70ffffff))
    drawArc(-47f,-47f,47f,47f,202f,98f,false,paint(WHITE,2f))
    drawCircle(0f,0f,48f,paint(0xd0ffffff,1.15f))
    ticks(0f,0f,75f,96,220,false)
    drawPath(path("M-5 -69 L0 -82 L5 -69Z"),paint(INK))
    drawCircle(0f,0f,37f+10*pulse,paint(WHITE,1.5f).apply { alpha = ((1-pulse)*214).toInt() })
    ball(0f,0f,32f + 4f*zoom)
    restore()
}

private fun mix(a: Float,b: Float,f: Float) = a + (b-a)*f

internal fun Canvas.course(
    terrain: Terrain, w: Float, h: Float, r: Round, aim: Float, pulse: Float,
    flight: Flight?, t: Float, close: Float, progress: Float, arrival: Float, forecast: Shot? = null, route: List<V> = emptyList()
) {
    val cx = w/2
    val base = h*0.738f
    val range = h*0.414f
    // Zoom around the pin, keeping it below the distance readout while rotating.
    val walk = r.stage == Stage.WALK || r.stage == Stage.ARRIVED
    val anchorX = if (walk) r.fromX else r.x
    val anchorY = if (walk) r.fromY else r.y
    val hole = r.hole()
    val distance = hypot(anchorX,hole.length-anchorY).toFloat().coerceAtLeast(0.05f)
    val angle = atan2(-anchorX,hole.length-anchorY).toFloat()
    val ca = cos(angle)
    val sa = sin(angle)
    // Keep a wide miss or a detour in view even after a short approach.
    var view = distance
    fun include(p:V) {
        val dx=p.x-anchorX
        val dy=p.y-anchorY
        val across=abs(dx*ca-dy*sa).toFloat()
        val along=(dx*sa+dy*ca).toFloat()
        view=max(view,max(across*range/(cx-24),along))
    }
    if (flight!=null) {
        val points=flight.shot.path
        for (i in points.indices step 16) include(points[i])
        include(points.last())
    } else if (walk) route.forEach { include(it) }
    else forecast?.let { include(it.path.last()) }
    val length = range/view
    val ox = anchorX.toFloat()
    val oy = anchorY.toFloat()
    fun sx(x: Double, y: Double) = cx + ((x-ox)*ca-(y-oy)*sa).toFloat()*length
    fun sy(x: Double, y: Double) = base - ((x-ox)*sa+(y-oy)*ca).toFloat()*length
    val putt = hole.lie(V(anchorX,anchorY))==Lie.GREEN && close > 0.55f && view<=distance*1.25f
    drawColor(PAPER.toInt())
    // Edge-to-edge map between two sweeping cuts. The type stays on the paper.
    val cut = Path().apply {
        moveTo(0f, h*0.283f)
        cubicTo(w*0.35f,h*0.292f,w*0.55f,h*0.186f,w,h*0.262f)
        lineTo(w,h*0.746f)
        cubicTo(w*0.77f,h*0.769f,w*0.56f,h*0.86f,0f,h*0.766f)
        close()
    }
    save()
    clipPath(cut)
    save()
    translate(cx,base)
    rotate(-Math.toDegrees(angle.toDouble()).toFloat())
    scale(length,length)
    translate(-ox,oy)
    drawColor(0xff00ac68.toInt())
    drawBitmap(terrain.bitmap,null,terrain.bounds,smooth)
    restore()
    if (putt) {
        // Redraw the green at screen resolution, independent of the camera zoom.
        val fade = ((close-0.55f)/0.45f).coerceIn(0f,1f)
        drawRect(0f,0f,w,h,paint(LIME).apply {
            alpha = (255*fade).toInt()
        })
        val ribbons = paint(0x212c9451,0.85f)
        for (i in 0..26) {
            val y = h*(i/29f)
            val trace = Path()
            trace.moveTo(0f,y)
            trace.cubicTo(w*0.33f,y+42f*sin(i*0.22f),w*0.77f,y-44f,w,y-16f)
            drawPath(trace,ribbons)
        }
        val line = paint(0x8a2a7c34,1.25f)
        save()
        rotate(Math.toDegrees(atan2(hole.downhill.x,hole.downhill.y)-angle).toFloat(),cx,h/2)
        for (i in -5..5) for (j in -2..11) {
            val x = cx + 44*i
            val y = h*0.25f + 52*j + 13*(i%2) - pulse*52f
            drawLine(x-4,y+3,x,y,line)
            drawLine(x,y,x+4,y+3,line)
        }
        restore()
    }
    restore()
    val px = sx(0.0,hole.length)
    val py = sy(0.0,hole.length)
    if (!walk && flight == null && forecast!=null) {
        val line=Path()
        val end=forecast.path.last()
        val x=sx(end.x,end.y)
        val y=sy(end.x,end.y)
        val tint = if (forecast.lie.penalty) RED else BLUE
        save()
        clipPath(cut)
        for ((i,p) in forecast.path.withIndex()) {
            if (i==0) line.moveTo(cx,base) else line.lineTo(sx(p.x,p.y),sy(p.x,p.y))
        }
        drawPath(line,paint(0x85ffffff,4f))
        drawPath(line,paint(tint,2.5f).apply {
            pathEffect=DashPathEffect(floatArrayOf(4f,7f),-pulse*11)
            strokeCap=Paint.Cap.ROUND
        })
        if (hypot(x-px,y-py)>16) {
            drawCircle(x,y,13f,paint(0x99ffffff))
            drawCircle(x,y,12f,paint(tint,2f))
            drawCircle(x,y,3.8f,paint(tint))
        }
        restore()
    }
    if (hypot(px-cx,py-base)>52f) pin(px,py,putt,pulse)
    if (flight != null) {
        val points = flight.shot.path
        val index = (points.lastIndex*t).toInt().coerceIn(points.indices)
        val trail = Path()
        for (i in 0..index) {
            val p = points[i]
            val x = sx(p.x,p.y)
            val y = sy(p.x,p.y) - p.z.toFloat()*min(length*.52f,6f)
            if (i==0) trail.moveTo(x,y) else trail.lineTo(x,y)
        }
        drawPath(trail,paint(0x8bffffff,5f))
        drawPath(trail,paint(BLUE,2.1f))
        val p = points[index]
        val z = p.z.toFloat()
        val x = sx(p.x,p.y)
        val y = sy(p.x,p.y)
        drawOval(x-6,y-3,x+6,y+3,paint(0x98052416))
        ball(x,y-min(length*.52f,6f)*z,(8+min(10f,z*1.8f) + 21*(1-t*7).coerceAtLeast(0f)) * if (flight.shot.inCup) ((1-t)*15).coerceIn(0f,1f) else 1f)
    } else if (walk) {
        val x = sx(r.x,r.y)
        val y = sy(r.x,r.y)
        val steps = route.zipWithNext { a,b -> (b-a).length() }
        var left = steps.sum()*progress
        var ux = cx
        var uy = base
        val trail = Path().apply { moveTo(cx,base) }
        val visited = Path().apply { moveTo(cx,base) }
        for (i in steps.indices) {
            val next=route[i+1]
            trail.lineTo(sx(next.x,next.y),sy(next.x,next.y))
            if (left>0) {
                val p=route[i]+(next-route[i])*(left/steps[i].coerceAtLeast(.0001)).coerceAtMost(1.0)
                ux=sx(p.x,p.y)
                uy=sy(p.x,p.y)
                visited.lineTo(ux,uy)
                left-=steps[i]
            }
        }
        drawPath(trail,paint(INK,2f).apply { pathEffect=DashPathEffect(floatArrayOf(5f,6f),0f) })
        drawPath(visited,paint(BLUE,4f))
        drawCircle(x,y,18f,paint(0xbeffffff,1f))
        ball(x,y,10f)
        drawCircle(ux,uy,14f+24*pulse,paint(BLUE).apply { alpha = ((1-pulse)*110).toInt() })
        drawCircle(ux,uy,10f,paint(WHITE))
        drawCircle(ux,uy,7f,paint(BLUE))
        if (arrival > 0f) drawCircle(x,y,h*arrival,paint(LOCK))
    } else sight(cx,base,aim,pulse,0f)
}

internal fun Canvas.instrument(w: Float,h: Float,m: Meter,power: Float,pulse: Float,green: Float,body: Boolean,left: Boolean) {
    val x = w/2
    val y = h/2
    val r = min(w*0.35f,h*0.17f)
    val ready = m.phase in Phase.ARMED..Phase.VALID
    val moving = m.phase > Phase.ARMED
    val dx = m.x.toFloat().coerceIn(-1.6f,1.6f)*r*0.62f
    val dy = m.y.toFloat().coerceIn(-1.6f,1.6f)*r*0.62f
    drawColor(0xffedf3ff.toInt())
    if (green > 0) drawCircle(x,y,h*0.7f*green,paint(LOCK))
    if (body && ready) {
        swingArc(x,y,r,m.progress.toFloat(),left)
        return
    }
    if (m.phase == Phase.REJECTED) {
        drawCircle(x,y,r*0.46f,paint(BLUE,2.5f))
        ball(x,y,32f)
        return
    }
    val target = r*0.46f
    val offset = if (moving) m.progress.toFloat()*r else dx
    val progress = if (ready) power else m.progress.toFloat()
    val accent = if (ready) INK else BLUE
    val hairline = paint(0x550b2443,0.85f)

    // The dial stays stationary. The translucent disc tracks the relative rotation.
    drawCircle(x,y+3,r+14f,paint(0x0b0d397a))
    drawCircle(x,y,r+14f,paint(if (ready) 0x20ffffff else 0xafffffff))
    drawCircle(x,y,r+14f,paint(0xe5ffffff,1.8f))
    drawArc(x-r-13,y-r-13,x+r+13,y+r+13,188f,82f,false,paint(WHITE,2f))
    drawLine(0f,y,w,y,hairline)
    drawLine(x,y-r-38,x,y+r+38,hairline)
    ticks(x,y,r,120,206,true)
    drawCircle(x,y,target,paint(INK,1.75f))
    drawCircle(x+offset,y+dy,target,paint(if (ready) 0x40ffffff else 0x351851ff))
    drawCircle(x+offset,y+dy,target,paint(if (ready) WHITE else accent,4f))
    if (ready) drawCircle(x,y,target+28*pulse,paint(WHITE,2f).apply { alpha = ((1-pulse)*224).toInt() })
    drawArc(x-r-14,y-r-14,x+r+14,y+r+14,-90f,360f*progress,false,
        paint(accent,5f).apply { strokeCap = Paint.Cap.ROUND })
    if (m.phase == Phase.AIM && hypot(dx,dy)>r*0.22f) {
        save()
        translate(x,y)
        rotate(Math.toDegrees(atan2(-dy.toDouble(),-dx.toDouble())).toFloat())
        val a = r-35
        val arrow = paint(BLUE,5f).apply { strokeCap = Paint.Cap.ROUND }
        drawLine(a-25,0f,a,0f,arrow)
        drawLine(a-10,-10f,a,0f,arrow)
        drawLine(a-10,10f,a,0f,arrow)
        restore()
    }
    ball(x+offset,y+dy+power*36,if (ready) 36f else 29f)
}

// The dial expands into a side view of a short virtual club. The phone is the
// handle, the ball stays on its tee and only the club follows measured progress.
internal fun Canvas.swingArc(x: Float, y: Float, r: Float, progress: Float, left: Boolean) {
    val cy = y-r*0.53f
    val stroke = paint(INK, r*.023f).apply { strokeCap = Paint.Cap.ROUND }
    val u = if (left) -1f else 1f
    val turn = -u*progress*63
    drawArc(x-r,cy-r,x+r,cy+r,23f,134f,false,paint(0x60324844,r*.012f))
    drawArc(x-r,cy-r,x+r,cy+r,90f,turn,false,paint(BLUE,r*.031f))
    for (i in -11..11) {
        save()
        rotate(i*6f,x,cy)
        drawLine(x,cy+1.05f*r,x,cy+(if (i%5 == 0) 1.13f else 1.09f)*r,paint(INK,r*.01f))
        restore()
    }
    val dot = r*0.102f
    ball(x,cy+r,dot)
    save()
    translate(x,cy)
    rotate(turn)
    drawLine(0f,0f,0f,r*.86f,stroke)
    drawLine(0f,r*.86f,r*.097f*u,r*.898f,paint(INK,r*.052f).apply { strokeCap=Paint.Cap.ROUND })
    val grip = RectF(-r*.095f,-r*.13f,r*.095f,r*.245f)
    drawRoundRect(grip,r*.035f,r*.035f,paint(INK))
    grip.inset(r*.014f,r*.014f)
    drawRoundRect(grip,r*.026f,r*.026f,paint(WHITE))
    drawCircle(0f,r*.058f,r*.041f,paint(BLUE))
    restore()
}
