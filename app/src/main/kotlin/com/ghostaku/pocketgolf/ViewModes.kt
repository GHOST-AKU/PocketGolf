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

internal enum class CameraMode(val label:String) {
    AUTO("电影"), TEE("球后"), CHASE("追球"), TABLE("箱庭"), SIDE("侧看"), TOP("俯视")
}

// All modes read the very same replay sample. The vertical plan remains the
// common endpoint for walking, cup detail and reduced-motion playback.
internal fun CameraMode.view(plan:MapCamera,hole:Hole,orbit:Orbit,manual:Float,
                             flight:Flight?,frame:Float,pos:V?,bank:Float,w:Float,h:Float):MapCamera {
    if(this==CameraMode.TOP || (bank==0f && manual==0f)) return plan
    if(this==CameraMode.AUTO) {
        val table=plan.table(hole,manual,w,h,orbit)
        return if(bank>0 && flight!=null && pos!=null)
            flight.direction.film(flight,table,frame,pos,bank,w,h) else table
    }
    val tilt=(manual+bank).coerceAtMost(1f)
    val cam=when(this) {
        CameraMode.TABLE -> plan.table(hole,tilt,w,h,orbit)
        CameraMode.SIDE -> plan.table(hole,tilt,w,h,orbit.copy(azimuth=orbit.azimuth-.59-PI/2))
            .copy(pitch=1.23*tilt)
        else -> {
            val chase=this==CameraMode.CHASE
            val pitch=if(chase) tilt*(1-.16f*bank) else tilt
            val angle=plan.heading+(orbit.azimuth-.59)*pitch*(1-bank)
            val zoom=mix(1f,orbit.zoom,pitch*(1-bank))
            val tee=teeView(hole,plan.eye.copy(z=0.0),angle,plan.scale*zoom,plan.anchorX,plan.anchorY,pitch,w)
            if(!chase || pos==null || bank<=0f) tee else tee.follow(hole,pos,bank,w,h)
        }
    }
    if(bank<=0 || pos==null) return cam
    // Off-line drives and unusual player rotations can otherwise put the
    // ball behind the near plane or outside the paper cutout.
    val ball=hole.world(pos)
    val depth=cam.depth(ball)
    val visible=if(depth*cam.convergence<-.65) cam.copy(convergence=-.65/depth) else cam
    val x=visible.x(ball)
    val y=visible.y(ball)
    return visible.copy(anchorX=visible.anchorX+(x.coerceIn(w*.13f,w*.87f)-x),
        anchorY=visible.anchorY+(y.coerceIn(h*.315f,h*.726f)-y))
}

// The 0.9 follow rig travels over the ground and limits apex magnification
// so the ball and its shadow can be read as a pair.
private fun MapCamera.follow(hole:Hole,pos:V,bank:Float,w:Float,h:Float):MapCamera {
    val ground=hole.world(pos.copy(z=0.0))
    val follow=bank.toDouble()
    val target=eye*(1-follow)+ground*follow
    val budget=h*.28
    val limit=budget/max(.01,pos.z*relief*(sinPitch+budget*convergence/scale*cosPitch))
    val zoom=minOf(scale,h*.414f/36f,limit.toFloat())
    val nextScale=mix(scale,zoom,bank)
    val lift=min(.102f*h,(pos.z*nextScale*sinPitch).toFloat()*.40f)
    return copy(eye=target,scale=nextScale,anchorX=mix(anchorX,w/2,bank),
        anchorY=mix(anchorY,h*.573f+lift,bank),convergence=convergence*nextScale/scale)
}
