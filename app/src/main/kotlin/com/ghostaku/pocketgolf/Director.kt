package com.ghostaku.pocketgolf

import golf.*
import kotlin.math.*

internal data class Orbit(val azimuth:Double=.59,val zoom:Float=1f)

// Pivot about the middle of the playing line. Weak perspective keeps the
// far shore readable. At zero tilt the pivot cancels exactly.
internal fun MapCamera.table(hole:Hole,tilt:Float,w:Float,h:Float,orbit:Orbit,guide:Boolean=false):MapCamera {
    if(tilt<=0f) return this
    val distance=(hole.cup-eye.copy(z=0.0)).length()
    val yaw=orbit.azimuth*tilt
    val pitch=.90*tilt
    val middle=(eye+hole.world(hole.cup))*.5
    val span=max(.45,distance)
    val fit=min(w*.74/(.22+abs(sin(orbit.azimuth))),
        h*(if(guide) .69 else .35)/(.16+abs(cos(orbit.azimuth))*.62))
    val factor=if(guide) min(1.12,fit/(span*scale)) else min(1.55,fit/(span*scale))
    val ppm=mix(scale,scale*factor.toFloat()*orbit.zoom,tilt)
    return MapCamera(middle,anchorX,mix(anchorY-(distance*.5*scale).toFloat(),
        h*(if(guide) .50f else .48f),tilt),ppm,heading+yaw,pitch,
        .30*tilt/max(span,w/ppm.toDouble()),1+.40*tilt)
}

internal enum class SequenceType { ROLL, LANDMARK, CROSSING, DRIVE, APPROACH }

// Evaluate the line once per replay, never in the swing or simulation loop.
internal class Direction(f:Flight) {
    private val hole=f.from.hole()
    private val end=f.touchdown
    private val target=f.world[end]
    private val start=f.world.first()
    private val delta=target-start
    private val length=max(6.0,hypot(delta.x,delta.y))
    private val heading=atan2(delta.x,delta.y)
    private val peak=f.path.maxOf { it.z }.coerceAtLeast(1.0)
    private val impact=f.shot.impacts.firstOrNull()?.index
    private val subject=impact?.let { f.world[it] } ?: target
    val type=when {
        end<2 -> SequenceType.ROLL
        impact!=null -> SequenceType.LANDMARK
        (0..end step 8).any { hole.lie(f.path[it])==Lie.WATER } ||
            abs(delta.z)>10 -> SequenceType.CROSSING
        length>135 -> SequenceType.DRIVE
        else -> SequenceType.APPROACH
    }
    // Pick the clearer side using sight lines through trunks, crowns and buildings.
    private val focusPoint=f.world[impact ?: end/2]
    private fun score(side:Int):Double {
        val focus=focusPoint
        val right=V(cos(heading),-sin(heading))*side.toDouble()
        var cost=0.0
        for(o in hole.scenery.objects) {
            val offset=o.origin-focus
            val along=offset dot right
            val cross=abs((offset cross right).z)
            val top=o.origin.z+when(o) { is Tree->o.height; is Building->o.height }
            if(along in .1..length && cross<o.span+6 && top>focus.z+along*.24)
                cost+=o.span+6-cross
        }
        for(i in 1..8) {
            val distance=length*i/12
            if(hole.height(focus+right*distance)>focus.z+distance*.24) cost+=10
        }
        return cost
    }
    private val side=if(type==SequenceType.ROLL || score(1)<=score(-1)) 1 else -1

    fun film(f:Flight,base:MapCamera,frame:Float,position:V,bank:Float,w:Float,h:Float):MapCamera {
        if(bank<=0 || type==SequenceType.ROLL) return base
        val flight=frame/end
        val ball=hole.world(position)
        val ground=ball.copy(z=ball.z-position.z)
        val pan=ease((flight-.12f)/.38f)
        val landing=ease((flight-.60f)/.38f)
        val focus=f.impactFocus(frame)
        val wide=when(type) {
            SequenceType.CROSSING -> 1.42
            SequenceType.DRIVE -> .83
            SequenceType.LANDMARK -> 1.15
            else -> .54
        }
        val azimuth=when(type) {
            SequenceType.LANDMARK -> .16+(wide-.16)*pan
            SequenceType.APPROACH -> .24+.30*pan+.64*landing
            else -> .10+(wide-.10)*pan+(2.15-wide)*landing
        }
        val turn=heading-side*azimuth-base.heading
        val yaw=base.heading+atan2(sin(turn),cos(turn))*bank
        val pitch=when(type) {
            SequenceType.APPROACH -> .95+.30*landing
            SequenceType.LANDMARK -> 1.05+.14*focus
            SequenceType.CROSSING -> 1.25+.09*landing
            else -> 1.40-.39*pan+.32*landing
        }
        val mid=(start+target)*.5
        val distant=if(type==SequenceType.CROSSING) .65*pan*(1-landing) else .0
        val settle=if(type==SequenceType.LANDMARK) .75*focus else .86*landing
        val subjectGround=if(impact!=null) subject.copy(z=hole.height(subject)) else target
        val aim=ground*(1-distant-settle)+mid*distant+subjectGround*settle
        // Keep a fixed landing or impact in view without a whip pan after a rebound.
        val ahead=aim-ground
        val span=max(12.0,min(86.0,length*.54))
        val centre=ground+ahead*min(1.0,span*.45/max(.01,ahead.length()))
        val opening=w/span
        val overview=if(type==SequenceType.CROSSING) w/(length*1.06) else opening*.81
        val zoom=opening+(overview-opening)*pan
        val close=min(w/18.0,w/(span*.46))
        val ppm=min(zoom+(close-zoom)*settle,h*.28/(max(peak*.28,position.z)*1.2))
        val scale=mix(base.scale,ppm.toFloat(),bank)
        val lens=.48*bank*scale/w
        val cam=MapCamera(base.eye*(1.0-bank)+centre*bank.toDouble(),
            mix(base.anchorX,w*.5f,bank),mix(base.anchorY,h*.61f,bank),scale,yaw,
            base.pitch*(1-bank)+pitch*bank,base.convergence*(1-bank)+lens,1.0+.14*bank)
        val bx=cam.x(ball)
        val by=cam.y(ball)
        return cam.copy(anchorX=cam.anchorX+(bx.coerceIn(w*.16f,w*.84f)-bx),
            anchorY=cam.anchorY+(by.coerceIn(h*.33f,h*.704f)-by))
    }
}
