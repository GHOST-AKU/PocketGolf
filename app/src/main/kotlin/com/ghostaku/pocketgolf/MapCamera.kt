package com.ghostaku.pocketgolf

import golf.*
import kotlin.math.*

/** Orthographic camera in local metres. At pitch=0 z cancels exactly.
 * No perspective divide, texture warp or second set of map coordinates. */
internal data class MapCamera(
    val eye:V, val anchorX:Float, val anchorY:Float, val scale:Float,
    val heading:Double, val pitch:Double
) {
    val sinPitch=sin(pitch)
    val cosPitch=cos(pitch)
    private val ca=cos(heading)
    private val sa=sin(heading)
    val toward=V(-sa*sinPitch,-ca*sinPitch,cosPitch)
    private val ux=scale*ca
    private val uy=-scale*sa
    private val vx=uy*cosPitch
    private val vy=-ux*cosPitch
    private val vz=-scale*sinPitch

    fun x(x:Double,y:Double)=anchorX+((x-eye.x)*ux+(y-eye.y)*uy).toFloat()
    fun y(x:Double,y:Double,z:Double)=anchorY+((x-eye.x)*vx+(y-eye.y)*vy+(z-eye.z)*vz).toFloat()
    fun x(p:V)=x(p.x,p.y)
    fun y(p:V)=y(p.x,p.y,p.z)
    fun forward(p:V)=sa*(p.x-eye.x)+ca*(p.y-eye.y)
}

internal fun ease(f:Float)=f.coerceIn(0f,1f).let { it*it*(3-2*it) }
internal fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t

// A low, lateral look over the tee. Keep the ball anchored to the white touch
// target and leave space on either side, even on narrow portrait displays.
internal fun teeView(hole:Hole,origin:V,angle:Double,scale:Float,x:Float,y:Float,
                     tilt:Float,width:Float):MapCamera {
    val d=(hole.cup-origin).length()
    val h=hole.height(origin)
    val close=hole.length<185
    val pitch=Math.toRadians(if(close) 49.0 else 55.0)*tilt
    val zoom=1f+tilt*(if(close) .29f else .43f)
    val yaw=asin(min(if(close) .118 else .215,width*.25/(max(d,1.0)*scale*zoom)))*tilt
    return MapCamera(origin.copy(z=h),x,y,scale*zoom,angle+yaw,pitch)
}

// Camera choreography uses the existing replay clock. Zero-height putts stay
// overhead. The final segment hands framing back to the cup or walking camera.
internal fun Flight.bank(frame:Float,initial:Float=0f):Float {
    if(touchdown<2) return 0f
    val end=min(path.lastIndex,if(feature) approach else path.lastIndex)
    if(end<2) return 0f
    val takeoff=min(end*.34f,touchdown*.42f)
    val settle=min(end*.36f,max(end*.22f,(end-touchdown).toFloat()))
    val rise=mix(initial,1f,ease(frame/max(1f,takeoff)))
    return rise*ease((end-frame)/max(1f,settle))
}

// Enlarge the landmark ahead of impact, then ease back into the flight camera.
// Keep it continuous through multiple contacts in the same cluster of trees.
internal fun Flight.impactFocus(frame:Float):Float {
    if(shot.impacts.isEmpty()) return 0f
    val radius=path.lastIndex*860f/shot.playbackMillis
    return ease(1f-shot.impacts.minOf { abs(it.index-frame) }/max(1f,radius))
}
