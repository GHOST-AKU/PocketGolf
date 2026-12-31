package com.ghostaku.pocketgolf

import golf.*
import kotlin.math.*

/** Tee-relative pinhole camera. The perspective term vanishes at the
 * perpendicular end of the orbit, giving the exact plan in metres. */
internal data class MapCamera(
    val eye:V, val anchorX:Float, val anchorY:Float, val scale:Float,
    val heading:Double, val pitch:Double, val convergence:Double=0.0,
    val relief:Double=1.0
) {
    val sinPitch=sin(pitch)
    val cosPitch=cos(pitch)
    val ca=cos(heading)
    val sa=sin(heading)
    val toward=V(-sa*sinPitch,-ca*sinPitch,cosPitch)
    val horizon get()=if(convergence==0.0) -1e6f else
        anchorY-(scale*cosPitch/(convergence*sinPitch)).toFloat()
    fun forward(p:V)=sa*(p.x-eye.x)+ca*(p.y-eye.y)
    fun depth(x:Double,y:Double,z:Double)=
        (sa*(x-eye.x)+ca*(y-eye.y))*sinPitch-(z-eye.z)*cosPitch*relief
    fun depth(p:V)=depth(p.x,p.y,p.z)
    fun lens(x:Double,y:Double,z:Double)=scale/max(.075,1+convergence*depth(x,y,z))
    fun x(x:Double,y:Double,z:Double=0.0)=anchorX+
        (((x-eye.x)*ca-(y-eye.y)*sa)*lens(x,y,z)).toFloat()
    fun y(x:Double,y:Double,z:Double)=anchorY-
        (((sa*(x-eye.x)+ca*(y-eye.y))*cosPitch+(z-eye.z)*relief*sinPitch)*lens(x,y,z)).toFloat()
    fun x(p:V)=x(p.x,p.y,p.z)
    fun y(p:V)=y(p.x,p.y,p.z)
}

internal fun ease(f:Float)=f.coerceIn(0f,1f).let { it*it*(3-2*it) }
internal fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t

// Camera choreography uses the existing replay clock. Zero-height putts stay
// overhead. The final segment hands framing back to the cup or walking camera.
internal fun Flight.bank(frame:Float,drone:Boolean=false):Float {
    if(touchdown<2) return 0f
    val end=min(path.lastIndex,if(feature) approach else path.lastIndex)
    if(end<2) return 0f
    val takeoff=if(drone) min(end*.19f,54f) else min(end*.34f,touchdown*.42f)
    val settle=if(drone) min(end*.27f,max(end*.15f,(end-touchdown).toFloat())) else min(end*.36f,max(end*.22f,(end-touchdown).toFloat()))
    val rise=ease(frame/max(1f,takeoff))
    return rise*ease((end-frame)/max(1f,settle))
}

// Enlarge the landmark ahead of impact, then ease back into the flight camera.
// Keep it continuous through multiple contacts in the same cluster of trees.
internal fun Flight.impactFocus(frame:Float):Float {
    if(shot.impacts.isEmpty()) return 0f
    val radius=path.lastIndex*860f/shot.playbackMillis
    return ease(1f-shot.impacts.minOf { abs(it.index-frame) }/max(1f,radius))
}
