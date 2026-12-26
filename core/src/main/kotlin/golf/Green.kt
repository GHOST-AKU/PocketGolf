package golf

import kotlin.math.*

const val BALL_RADIUS = .021335
const val CUP_RADIUS = .054

// A local break lives in hole coordinates. The green overlay and roll integrator
// both query this field. Leave the opening lesson's straight line undisturbed.
fun Hole.slopeAt(p:V):V {
    if (length==30.0) return downhill
    val d=p-cup
    val deflection=when (length.toInt()%4) {
        0 -> V(.009*sin(d.y*.39), .003*sin(d.x*.3))
        1 -> V(-.008*tanh(d.x/4),.006*sin(d.y*.55))
        2 -> V(.007*sin((d.x+d.y)*.42),.007*sin((d.x+d.y)*.42))
        else -> V(.008*sin(d.x*.37),-.007*sin(d.y*.51))
    }
    return downhill+deflection
}

enum class CupResult { NONE, DIRECT, RIM, LIP_OUT }

// Passive assistance is confined to the last few centimetres of ground roll.
// No flag position or distance is passed to the launch model.
internal object Cup {
    fun result(delta:V,velocity:V,travel:Double):CupResult {
        val distance=delta.length()
        if(distance>.22) return CupResult.NONE
        val speed=velocity.length()
        val along=delta dot velocity.unit()
        if(along<0 && distance>CUP_RADIUS) return CupResult.NONE
        val miss=abs((delta cross velocity.unit()).z)
        val slow=(1-speed/2.65).coerceIn(0.0,1.0)
        val reach=CUP_RADIUS+.145*slow-.024*(1-slow).pow(5)
        // A centre strike can carry speed. A glancing one needs more time
        // above the opening. Test along the segment, not just at its end.
        if(speed<=2.65 && miss<=reach &&
            along<=sqrt(max(0.0,reach*reach-miss*miss))+travel &&
            (speed>.015 || distance<=reach)) {
            return if(miss<=.038) CupResult.DIRECT else CupResult.RIM
        }
        if (speed in .7..3.25 && miss in 0.034..0.083 && along in 0.0..travel)
            return CupResult.LIP_OUT
        return CupResult.NONE
    }

    // Append ground samples for the entry line and an optional roll around
    // the lip. The visual drop starts only after the ball reaches the opening.
    fun finish(path:MutableList<V>,centre:V,p:V,v:V,rim:Boolean):Double {
        val offset=p-centre
        val side=if ((offset cross v).z<0) -1.0 else 1.0
        val turn=if(rim) side*PI*.91 else 0.0
        val steps=if(rim) 40 else 15
        var extra=0.0
        for(i in 1..steps) {
            val f=i.toDouble()/steps
            val theta=turn*f*f
            val factor=(1-f)*(if(rim) 1+.55*f else 1.0)
            val position=centre+V(offset.x*cos(theta)-offset.y*sin(theta),
                offset.x*sin(theta)+offset.y*cos(theta))*factor
            extra+=(position-path.last()).length()
            path.add(position)
        }
        return extra
    }
}

val Hole.district:String get()=when(Bay.holes.indexOf(this)) {
    in 0..3 -> "海湾湿地"
    in 4..8 -> "松林山丘"
    in 9..13 -> "海岛沙丘"
    else -> "悬崖海岸"
}
