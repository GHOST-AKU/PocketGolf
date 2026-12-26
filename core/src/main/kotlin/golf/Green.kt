package golf

import kotlin.math.*

const val BALL_RADIUS = .021335
const val CUP_RADIUS = .054

// Positive relief creates a ridge through the pin, negative a swale.
// Coordinates and span in metres. Both roll and the putting grid use -grad(h).
data class GreenContour(val degrees:Double, val relief:Double, val span:Double) {
    private val axis=V(cos(Math.toRadians(degrees)),sin(Math.toRadians(degrees)))
    init { require(span>0) }
    fun height(d:V)=relief*span*(cos((axis dot d)/span)-1)
    fun downhill(d:V)=axis*(relief*sin((axis dot d)/span))
}

fun Hole.slopeAt(p:V)=downhill+contour.downhill(p-cup)

enum class CupResult { NONE, DIRECT, RIM, LIP_OUT, ASSISTED }

private object ArcadeAssist {
    fun catches(speed:Double, miss:Double):Boolean {
        // A dead-weight putt can miss by 16 cm. At pace only a central hit qualifies.
        val reach=.16-.13*(speed/2.65).coerceIn(0.0,1.0)
        return speed<=2.65 && miss<=reach
    }
}

internal object Cup {
    // Approximate a capture by the time available to fall one ball radius.
    private val dropSeconds=sqrt(2*BALL_RADIUS/9.81)

    fun result(delta:V,velocity:V,travel:Double,assist:Boolean):CupResult {
        val distance=delta.length()
        val speed=velocity.length()
        if (speed==0.0) return if(distance<=CUP_RADIUS) CupResult.DIRECT else CupResult.NONE
        val direction=velocity.unit()
        val along=delta dot direction
        if(along<0) return CupResult.NONE
        val miss=abs((delta cross direction).z)
        if(miss<CUP_RADIUS) {
            val halfChord=sqrt(CUP_RADIUS*CUP_RADIUS-miss*miss)
            if(along<=halfChord+travel && speed*dropSeconds<=2*halfChord)
                return if(miss<=.038) CupResult.DIRECT else CupResult.RIM
        }
        // Wait for closest approach or the final rolling tick. Never steer the ball.
        if(assist && (along<=travel || speed<.015) &&
            ArcadeAssist.catches(speed,if(along<=travel) miss else distance))
            return CupResult.ASSISTED
        if(speed in .7..3.25 && miss in .034..(CUP_RADIUS+BALL_RADIUS) && along<=travel)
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
