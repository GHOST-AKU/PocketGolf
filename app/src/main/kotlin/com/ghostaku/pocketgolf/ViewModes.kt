package com.ghostaku.pocketgolf

import golf.*
import kotlin.math.*

internal fun teeView(hole:Hole,origin:V,angle:Double,scale:Float,x:Float,y:Float,
                     tilt:Float,width:Float):MapCamera {
    val d=(hole.cup-origin).length()
    val eye=hole.world(origin)
    val span=(scale*lensFor(d)).coerceIn(width*.52,width*1.26)
    val t=tilt.toDouble()
    val close=ease(((d-5)/40).toFloat()).toDouble()
    val pitch=Math.toRadians(54.0+14*close)*t
    val zoom=(1+1.62*t*t*t)/cos(pitch)
    val target=1-.28*t*t
    val q=if(tilt==0f) 0.0 else (zoom*cos(pitch)/target-1)*scale/(span*sin(pitch))
    return MapCamera(eye,x,y,(scale*zoom).toFloat(),angle,pitch,q,1+.50*t*close)
}

internal enum class CameraMode(val label:String,val framing:String) {
    AUTO("电影","随地形调度，越水时拉远，落地时绕到侧前方"),
    TEE("球后","从发球位置看球飞远"),
    CHASE("追球","像无人机一样，跟随球转向、爬升和俯冲"),
    TABLE("箱庭","斜上方看整条球道，横拖可以环视"),
    SIDE("侧看","从正侧面观察弹道和落地角度"),
    TOP("俯视","垂直看球路和落点")
}

private fun MapCamera.blend(other:MapCamera,t:Float):MapCamera {
    if(t<=0f) return this
    if(t>=1f) return other
    val f=t.toDouble()
    val yaw=other.heading-heading
    return MapCamera(eye*(1-f)+other.eye*f,mix(anchorX,other.anchorX,t),mix(anchorY,other.anchorY,t),
        scale*(other.scale/scale).pow(t),heading+atan2(sin(yaw),cos(yaw))*f,
        pitch+(other.pitch-pitch)*f,convergence+(other.convergence-convergence)*f,
        relief+(other.relief-relief)*f)
}

private fun MapCamera.framed(ball:V,w:Float,h:Float):MapCamera {
    val dz=depth(ball)
    val c=if(dz*convergence<-.65) copy(convergence=-.65/dz) else this
    val x=c.x(ball)
    val y=c.y(ball)
    return c.copy(anchorX=c.anchorX+(x.coerceIn(w*.13f,w*.87f)-x),
        anchorY=c.anchorY+(y.coerceIn(h*.315f,h*.726f)-y))
}

// Start from the actual last displayed pose, including a partially completed
// orbit. This also allows a second selection during the transition.
internal class CameraChange {
    private var last:MapCamera?=null
    private var start:MapCamera?=null
    fun begin() { start=last }
    fun resolve(goal:MapCamera,t:Float,ball:V?,w:Float,h:Float):MapCamera {
        val source=start
        val pose=if(source==null || t>=1f) goal else {
            val moving=source.blend(goal,t)
            if(ball==null) moving else moving.framed(ball,w,h)
        }
        last=pose
        return pose
    }
}

// Start each mode with its own composition, even before the player strikes.
private fun CameraMode.preview(plan:MapCamera,hole:Hole,orbit:Orbit,t:Float,w:Float,h:Float):MapCamera {
    if(t<=0f || this==CameraMode.TOP) return plan
    val turn=orbit.azimuth-.59
    val span=(hole.cup-plan.eye.copy(z=0.0)).length().coerceAtLeast(.45)
    val middle=(plan.eye+hole.world(hole.cup))*.5
    return when(this) {
        CameraMode.TABLE -> plan.table(hole,t,w,h,orbit).copy(pitch=.71*t,convergence=0.0)
        CameraMode.AUTO -> plan.table(hole,t,w,h,orbit.copy(azimuth=turn-.39,zoom=orbit.zoom*1.13f))
            .copy(pitch=1.17*t,convergence=.55*t/max(span,w/plan.scale.toDouble()))
        CameraMode.SIDE -> plan.blend(MapCamera(middle,w*.5f,h*.56f,
            (.72*w/span).toFloat()*orbit.zoom,plan.heading-PI/2+turn,1.36),t)
        CameraMode.CHASE -> {
            val width=(span*.44).coerceIn(7.0,40.0)/orbit.zoom
            plan.blend(MapCamera(plan.eye,w*.5f,h*.66f,(w/width).toFloat(),
                plan.heading+turn,.88,1/(width*1.14)),t)
        }
        else -> teeView(hole,plan.eye.copy(z=0.0),plan.heading+turn*t,
            plan.scale*mix(1f,orbit.zoom,t),plan.anchorX,plan.anchorY,t,w)
    }
}

// The tracking point is the ball in world space, including elevation and
// airborne height. A short secant smooths the bearing across adjacent samples.
private fun Flight.drone(base:MapCamera,frame:Float,ball:V,bank:Float,w:Float,h:Float):MapCamera {
    val end=touchdown.coerceAtLeast(1)
    val radius=(end/12).coerceIn(2,24)
    fun sample(at:Float):V {
        val j=at.coerceIn(0f,end.toFloat())
        val i=j.toInt()
        val part=(j-i).toDouble()
        return world[i]*(1-part)+world[min(end,i+1)]*part
    }
    val at=min(frame,end.toFloat())
    val delta=sample(at+radius)-sample(at-radius)
    val initial=world[min(radius,end)]-world.first()
    val heading=atan2(initial.x,initial.y)
    val turn=atan2(delta.x,delta.y)-heading
    // Do not whip the rig through 180 degrees on a rebound.
    val yaw=heading+atan2(sin(turn),cos(turn)).coerceIn(-.8,.8)
    val slope=atan2(delta.z,hypot(delta.x,delta.y).coerceAtLeast(.1))
    val descent=ease((at/end-.58f)/.42f)
    val pitch=(1.18+.32*slope-.16*descent).coerceIn(.74,1.34)
    val carry=(world[end]-world.first()).length()
    val width=(8.0+carry*.13).coerceIn(9.0,36.0)*(1-.12*descent)
    val next=MapCamera(ball,w*.5f,h*(.54f+.045f*descent),(w/width).toFloat(),
        yaw,pitch,1.0/(width*1.08))
    // Interpolate the screen-space lock as well as the rig. Blending world
    // pivots alone makes a long drive swing off frame during the pullback.
    val cam=base.blend(next,bank)
    val x=mix(base.x(ball),next.anchorX,bank)
    val y=mix(base.y(ball),next.anchorY,bank)
    return cam.copy(anchorX=cam.anchorX+x-cam.x(ball),anchorY=cam.anchorY+y-cam.y(ball))
}

internal fun CameraMode.view(plan:MapCamera,hole:Hole,orbit:Orbit,manual:Float,
                             flight:Flight?,frame:Float,pos:V?,bank:Float,w:Float,h:Float):MapCamera {
    if(this==CameraMode.TOP || (bank<=0f && manual<=0f)) return plan
    if(flight==null || pos==null || bank<=0f) return preview(plan,hole,orbit,manual,w,h)
    val ball=hole.world(pos)
    val base=preview(plan,hole,orbit,manual,w,h)
    val cam=when(this) {
        CameraMode.AUTO -> flight.direction.film(flight,base,frame,pos,bank,w,h)
        CameraMode.CHASE -> flight.drone(base,frame,ball,bank,w,h)
        CameraMode.SIDE -> {
            val start=flight.world.first()
            val end=flight.world[flight.touchdown]
            val delta=end-start
            val line=atan2(delta.x,delta.y)-PI/2
            val span=max(6.0,hypot(delta.x,delta.y))
            val ppm=min(.71*w/span,.24*h/flight.profileHeight)
            base.blend(MapCamera((start+end)*.5,w*.50f,h*.595f,ppm.toFloat(),line,1.385),bank)
        }
        else -> preview(plan,hole,orbit,(manual+bank).coerceAtMost(1f),w,h)
    }
    return cam.framed(ball,w,h)
}
