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

internal fun Canvas.pin(x: Float,y: Float, putt: Boolean, phase: Float, radius:Float, foreshortening:Float=1f) {
    save()
    translate(x,y)
    if(!putt && radius<18f) {
        drawCircle(0f,0f,21f,paint(0x99ffffff,1.35f))
        drawCircle(0f,0f,21f+phase*19f,paint(WHITE,1.5f).apply { alpha = ((1-phase)*220).toInt() })
    }
    if (!putt) {
        drawPath(path("M0 0 L31 12 L49 11 L27 8 Z"),paint(0x36405e14))
        drawOval(-8f,-4f,8f,4f,paint(INK))
        drawLine(0f,0f,0f,-55f,paint(INK,2.6f))
        drawPath(path("M1 -55 L40 -43 L1 -31Z"),paint(RED))
    } else {
        // The cut edge, not the ring or the shadow, defines the opening.
        scale(1f,foreshortening)
        drawCircle(0f,0f,radius,paint(0xff0a1516))
        drawArc(-radius*.93f,-radius*.92f,radius*.93f,radius*.92f,204f,132f,false,
            paint(0xff49635b,radius*.115f))
        drawArc(-radius*.97f,-radius*.97f,radius*.97f,radius*.97f,24f,132f,false,
            paint(0xffdcf0d2,radius*.055f))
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

private fun Canvas.sight(x: Float,y: Float,aim: Float,pulse: Float,ballRadius: Float) {
    save()
    translate(x,y)
    rotate(aim)
    if (ballRadius>0f) {
        drawCircle(0f,0f,32f,paint(0xbaffffff,1.4f))
        ticks(0f,0f,46f,72,180,false)
        drawPath(path("M-4 -44 L0 -55 L4 -44Z"),paint(INK))
        drawCircle(1f,2f,ballRadius+1f,paint(0x50163415))
        rollingBall(0f,0f,ballRadius,0.0,0f)
        restore()
        return
    }
    drawCircle(0f,2f,48f,paint(0x19253f10))
    drawCircle(0f,0f,48f,paint(0x70ffffff))
    drawArc(-47f,-47f,47f,47f,202f,98f,false,paint(WHITE,2f))
    drawCircle(0f,0f,48f,paint(0xd0ffffff,1.15f))
    ticks(0f,0f,75f,96,220,false)
    drawPath(path("M-5 -69 L0 -82 L5 -69Z"),paint(INK))
    drawCircle(0f,0f,37f+10*pulse,paint(WHITE,1.5f).apply { alpha = ((1-pulse)*214).toInt() })
    ball(0f,0f,32f)
    restore()
}


internal fun Canvas.course(
    terrain: Terrain, w: Float, h: Float, r: Round, aim: Float, pulse: Float,
    flight: Flight?, t: Float, progress: Float, arrival: Float, forecast: Shot? = null, route: List<V> = emptyList(),
    tilt:Float=0f, autoTilt:Boolean=true
) {
    val hole=r.hole()
    val walk=r.stage==Stage.WALK || r.stage==Stage.ARRIVED
    val origin=if (walk) V(r.fromX,r.fromY) else r.pos()
    val distance=(hole.cup-origin).length().coerceAtLeast(.001)
    val angle0=atan2(-origin.x,hole.length-origin.y)
    val turn=atan2(-r.x,hole.length-r.y)-angle0
    val track=if(walk) ((progress-.38f)/.62f).coerceIn(0f,1f) else 0f
    val focus=track*track*(3-2*track)
    val angle=(angle0+atan2(sin(turn),cos(turn))*focus).toFloat()
    val ca=cos(angle)
    val sa=sin(angle)
    val range=h*.414f
    val normal=lensFor(distance).toFloat()
    fun across(p:V)=((p.x-origin.x)*ca-(p.y-origin.y)*sa).toFloat()
    fun along(p:V)=((p.x-origin.x)*sa+(p.y-origin.y)*ca).toFloat()
    var view=normal
    var cx=w/2
    var base=h*.738f
    val frame=(flight?.path?.lastIndex ?: 0)*t
    val index=frame.toInt().coerceAtLeast(0)
    val ballPosition=flight?.let {
        val f=(frame-index).toDouble()
        it.path[index]*(1-f)+it.path[min(index+1,it.path.lastIndex)]*f
    }
    if(walk) {
        // Interpolate the projected landing point as well as scale. This keeps
        // the destination on screen even when a long putt overshot the pin.
        val cos0=cos(angle0)
        val sin0=sin(angle0)
        fun startX(p:V)=((p.x-origin.x)*cos0-(p.y-origin.y)*sin0).toFloat()
        fun startY(p:V)=((p.x-origin.x)*sin0+(p.y-origin.y)*cos0).toFloat()
        for(p in route) view=max(view,max(abs(startX(p))*range/(cx-27),startY(p)))
        val startScale=range/view
        view*= (lensFor(r.distance()).toFloat()/view).pow(focus)
        val target=r.pos()
        cx+=(1-focus)*startX(target)*startScale-across(target)*range/view
        base-=(1-focus)*startY(target)*startScale-along(target)*range/view
    }
    if(flight!=null && ballPosition!=null) {
        val ballX=across(ballPosition)
        val ballY=along(ballPosition)
        val initialScale=range/normal
        // Pan past a long miss instead of pulling the tee camera back as clubs change.
        val extent=w/2-32
        val dx=ballX*initialScale
        val dy=ballY*initialScale
        cx+=dx.coerceIn(-extent,extent)-dx
        base+=dy-dy.coerceIn(-h*.012f,range)
        if (flight.feature) {
            val gap=(ballPosition-flight.cup).length().toFloat()
            val start=(flight.contact-flight.approach).coerceAtLeast(1)
            val zoomIn=ease((frame-flight.approach)/start/.80f)
            val zoomOut=if(flight.shot.inCup) 0f else ease((gap-.36f)/1.1f)
            val f=zoomIn*(1-zoomOut)
            val target=max(.58f,gap*2.65f).coerceAtMost(normal)
            view=normal*(target/normal).pow(f)
            val ppm=range/view
            val tx=ballX*.5f
            val ty=(ballY+distance.toFloat())*.5f
            // Zoom about the midpoint in world space to avoid overshooting on long chips.
            cx=mix(cx,w/2-tx*ppm,f)
            val oldPin=base-distance.toFloat()*initialScale
            val newPin=h*.515f+(ty-distance.toFloat())*ppm
            base=mix(oldPin,newPin,f)+distance.toFloat()*ppm
        }
    }
    val bank=if(autoTilt && flight!=null) flight.bank(frame) else 0f
    val collision=if(bank>0 && flight!=null) bank*flight.impactFocus(frame) else 0f
    val slant=when {
        walk -> 0f
        flight==null -> tilt
        !autoTilt -> 0f
        flight.touchdown<2 -> tilt*ease(1f-t*4)
        tilt>0 -> flight.bank(frame,tilt)
        else -> bank
    }
    // Travel along the shot with a fixed heading. A stable target on the
    // ground lets the player read altitude and avoids camera roll at impact.
    val pitch=slant*(1-.16f*bank)
    var camera=teeView(hole,origin,angle.toDouble(),range/view,cx,base,pitch,w)
    if(ballPosition!=null && bank>0) {
        val ground=hole.world(ballPosition.copy(z=0.0))
        val follow=bank.toDouble()
        val target=camera.eye*(1-follow)+ground*follow
        // Bound the projected separation of ball and shadow at the apex.
        val k=camera.convergence/camera.scale
        val budget=h*.28
        val limit=budget/max(.01,ballPosition.z*camera.relief*
            (camera.sinPitch+budget*k*camera.cosPitch))
        val zoom=minOf(camera.scale,range/36f,limit.toFloat())
        val nextScale=mix(camera.scale,zoom,bank)
        val lift=min(.102f*h,(ballPosition.z*nextScale*camera.sinPitch).toFloat()*.40f)
        camera=camera.copy(eye=target,scale=nextScale,anchorX=mix(cx,w/2,bank),
            anchorY=mix(base,h*.573f+lift,bank),
            convergence=camera.convergence*nextScale/camera.scale)
    }
    val length=camera.scale
    fun sx(x: Double, y: Double)=camera.x(x,y,if(slant==0f) 0.0 else hole.height(x,y))
    fun sy(x: Double, y: Double)=camera.y(x,y,if(slant==0f) 0.0 else hole.height(x,y))
    val px=sx(0.0,hole.length)
    val py=sy(0.0,hole.length)
    val putt=(view<=19f || r.putt()) && (!walk || focus>.6f)
    // A single minimum magnification preserves the 108 : 42.67 ratio.
    // Use local perspective scale at each point in a tilted view.
    val localScale=if(putt) puttingScale(length) else length
    val pinScale=if(putt) puttingScale(camera.lens(0.0,hole.length,hole.height(hole.cup)).toFloat()) else length
    val cupRadius=(pinScale*CUP_RADIUS).toFloat()
    val ballRadius=(localScale*BALL_RADIUS).toFloat()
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
    terrain.draw(this,camera,w,h,stationary=flight==null && !walk && (tilt==0f || tilt==1f))
    if (putt) greenMesh(hole,camera,w,h,pulse)
    restore()
    if (!walk && flight == null && forecast!=null) {
        val line=Path()
        val end=forecast.path.last()
        val x=sx(end.x,end.y)
        val y=sy(end.x,end.y)
        val tint = if (forecast.lie.penalty || forecast.impacts.isNotEmpty()) RED else BLUE
        save()
        clipPath(cut)
        for ((i,p) in forecast.path.withIndex()) {
            if(i==0) line.moveTo(cx,base)
            else if(i%3==0 || i==forecast.path.lastIndex) {
                val point=if(slant==0f) p else hole.world(p.copy(z=0.0))
                line.lineTo(camera.x(point),camera.y(point))
            }
        }
        drawPath(line,paint(0x85ffffff,4f))
        drawPath(line,paint(tint,2.5f).apply {
            pathEffect=DashPathEffect(floatArrayOf(4f,7f),-pulse*11)
            strokeCap=Paint.Cap.ROUND
        })
        val obstruction=forecast.impacts.firstOrNull()
        if(obstruction!=null) {
            val point=hole.world(forecast.path[obstruction.index].copy(z=0.0))
            drawCircle(camera.x(point),camera.y(point),6f,paint(WHITE))
            drawCircle(camera.x(point),camera.y(point),4.6f,paint(RED))
        }
        if (hypot(x-px,y-py)>16) {
            drawCircle(x,y,13f,paint(0x99ffffff))
            drawCircle(x,y,12f,paint(tint,2f))
            drawCircle(x,y,3.8f,paint(tint))
        }
        restore()
    }
    if (py in h*.26f..h*.78f && px in 0f..w) pin(px,py,putt,pulse,cupRadius,camera.cosPitch.toFloat())
    if (flight != null && ballPosition!=null) {
        val points=flight.path
        val p=ballPosition
        val frac=frame-index
        val next=min(index+1,points.lastIndex)
        val z=p.z.toFloat()
        val x=sx(p.x,p.y)
        val y=sy(p.x,p.y)
        val flying=hole.world(p)
        val ballX=camera.x(flying)
        val airborne=camera.y(flying)
        val trail=Path()
        // Leave only a short wake in a close-up, so the line cannot cover the cup.
        val first=if(putt) max(0,index-15) else if(bank>.5f) max(0,index-96) else 0
        for(i in first..index) {
            val point=flight.world[i]
            val u=camera.x(point)
            val v=camera.y(point)
            if(i==first) trail.moveTo(u,v) else trail.lineTo(u,v)
        }
        trail.lineTo(ballX,airborne)
        save()
        clipPath(cut)
        if(putt) drawPath(trail,paint(0x59385352,1.65f))
        else {
            drawPath(trail,paint(0x8bffffff,5f))
            drawPath(trail,paint(BLUE,2.1f))
        }
        restore()
        flight.shot.impacts.lastOrNull { index-it.index in 0..42 }?.let {
            val f=(index-it.index)/42f
            val point=flight.world[it.index]
            drawCircle(camera.x(point),camera.y(point),6f+22*f,paint(RED,2.6f).apply { alpha=(235*(1-f)).toInt() })
        }
        val sink=if(flight.shot.inCup) ease((frame-flight.shot.cupIndex)/
            (points.lastIndex-flight.shot.cupIndex).coerceAtLeast(1)*2.5f-1.5f) else 0f
        val airborneRadius=(8+min(9f,z*1.55f))*(1-.35f*collision)+21*(1-t*7).coerceAtLeast(0f)
        val radius=if(putt && z<=0) ballRadius else airborneRadius
        if(radius>.4f && sink<1f) {
            if(sink==0f) drawOval(x-radius,y-radius*.65f+1.6f,x+radius,y+radius*.8f+1.6f,paint(0x7c052416))
            val dist=flight.travelled[index]*(1-frac)+flight.travelled[next]*frac
            val direction=points[next]-points[max(0,index-1)]
            val turn=Math.toDegrees(atan2(direction.x,direction.y)-angle).toFloat()
            if(z>0) ball(ballX,airborne,radius)
            else {
                val cy=y+sink*cupRadius*.22f
                save()
                if(sink>0) clipPath(Path().apply { addCircle(px,py,cupRadius,Path.Direction.CW) })
                rollingBall(x,cy,radius,dist/BALL_RADIUS,turn)
                if(sink>0) drawCircle(x,cy,radius+.5f,paint(0xff0a1516).apply { alpha=(255*sink).roundToInt() })
                restore()
            }
        }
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
        save()
        clipPath(cut)
        drawPath(trail,paint(INK,2f).apply { pathEffect=DashPathEffect(floatArrayOf(5f,6f),0f) })
        drawPath(visited,paint(BLUE,4f))
        drawCircle(x,y,18f,paint(0xbeffffff,1f))
        ball(x,y,10f)
        drawCircle(ux,uy,14f+24*pulse,paint(BLUE).apply { alpha = ((1-pulse)*110).toInt() })
        drawCircle(ux,uy,10f,paint(WHITE))
        drawCircle(ux,uy,7f,paint(BLUE))
        restore()
        if (arrival > 0f) drawCircle(x,y,h*arrival,paint(LOCK))
    } else {
        val delta=Math.toRadians(aim.toDouble())+angle-camera.heading
        val bearing=Math.toDegrees(atan2(sin(delta),cos(delta)*camera.cosPitch))
        sight(cx,base,bearing.toFloat(),pulse,if(putt) ballRadius else 0f)
    }
    if(arrival<=0f) ruler(80f,h*.685f,length)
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
