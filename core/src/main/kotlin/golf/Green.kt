package golf

import kotlin.math.*

const val BALL_RADIUS = .021335
const val CUP_RADIUS = .054

enum class CupResult { NONE, DIRECT, RIM, LIP_OUT }

// A rolling centre crossing the opening always scores. Sweep each segment
// so even a fast glancing putt cannot jump over a short chord in one tick.
internal object Cup {
    fun result(delta:V,velocity:V,travel:Double):CupResult {
        val direction=velocity.unit()
        val along=delta dot direction
        val closest=delta-direction*along.coerceIn(0.0,travel)
        val miss=abs((delta cross direction).z)
        if(closest.length()<=CUP_RADIUS) {
            return if(miss<=CUP_RADIUS-BALL_RADIUS) CupResult.DIRECT else CupResult.RIM
        }
        // Only an outer graze can lip out. Never reject a centre crossing.
        if(along in 0.0..travel && miss<CUP_RADIUS+BALL_RADIUS) return CupResult.LIP_OUT
        return CupResult.NONE
    }

    // Follow the incoming tangent to the lip. Preserve the entry side and
    // roll around the rim before dropping. Never tween a short putt to centre.
    data class Entry(val index:Int,val roll:Double)
    fun finish(path:MutableList<V>,centre:V,p:V,v:V,rim:Boolean):Entry {
        val heading=v.unit()
        val along=(centre-p) dot heading
        val miss=abs(((centre-p) cross heading).z)
        val advance=if((centre-p).length()<=CUP_RADIUS) 0.0 else
            max(0.0,along-sqrt(max(0.0,CUP_RADIUS*CUP_RADIUS-miss*miss)))
        val at=p+heading*advance
        var extra=0.0
        fun append(point:V) {
            extra+=(point-path.last()).length()
            path.add(point)
        }
        if(advance>0) append(at)
        val entryIndex=path.lastIndex
        val offset=at-centre
        val turn=if((offset cross heading).z<0) -1.0 else 1.0
        val count=if(rim) 36 else 14
        for(i in 1 until count) {
            val t=i.toDouble()/count
            val radial=if(rim) {
                // Angular momentum determines the side and length of the orbit.
                val grazing=(miss/CUP_RADIUS).coerceIn(0.0,1.0)
                val theta=turn*PI*(.38+.66*grazing+.15*min(1.0,v.length()/2))*t
                val fall=((t-.58)/.42).coerceIn(0.0,1.0)
                V(offset.x*cos(theta)-offset.y*sin(theta),
                    offset.x*sin(theta)+offset.y*cos(theta))*(1-.22*t-.78*fall*fall)
            } else {
                // Tangent-continuous entry with a little forward travel inside the cup.
                offset*(1-smooth(t))+heading*(offset.length()*1.7*t*(1-t)*(1-t))
            }
            append(centre+radial)
        }
        append(centre)
        return Entry(entryIndex,extra)
    }
}
