package golf

import kotlin.math.hypot

// The placement anchors set the centre and bearing only. Every feature
// uses the same map units per metre, including the 30 m opening hole.
const val ATLAS_SCALE=.205f
internal class Bearing(val x:Int,val y:Int,val endX:Int,val endY:Int)
class Stretch internal constructor(b:Bearing,h:Hole) {
    val length=h.length.toFloat()*ATLAS_SCALE
    private val factor=length/hypot((b.endX-b.x).toFloat(),(b.endY-b.y).toFloat())
    val dx=(b.endX-b.x)*factor
    val dy=(b.endY-b.y)*factor
    val x=(b.x+b.endX-dx)/2
    val y=(b.y+b.endY-dy)/2
    val endX=x+dx
    val endY=y+dy
    fun distance(px:Float,py:Float):Float {
        val t=(((px-x)*dx+(py-y)*dy)/(length*length)).coerceIn(0f,1f)
        return hypot(px-x-t*dx,py-y-t*dy)
    }
}

val bayLayout=listOf(
    Bearing(164,219,118,207),Bearing(91,196,55,122),Bearing(62,95,145,35),
    Bearing(175,36,276,37),Bearing(304,53,330,128),Bearing(325,155,290,199),
    Bearing(257,184,259,79),Bearing(230,81,130,108),Bearing(132,136,212,201),
    Bearing(144,260,58,289),Bearing(50,318,75,420),Bearing(94,441,146,453),
    Bearing(173,450,273,450),Bearing(300,431,332,361),Bearing(329,332,236,258),
    Bearing(207,268,169,309),Bearing(137,313,126,407),Bearing(155,411,254,329)
).mapIndexed { i,b -> Stretch(b,Bay.holes[i]) }

// Coordinates are in the same fixed plan units as the overview, never
// display pixels. Only the path length crosses the boundary into metres.
data class PlanPoint(val x:Float,val y:Float)

class TeeWalk internal constructor(val from:Int) {
    val to=from+1
    val points=buildList {
        val origin=bayLayout[from]
        val target=bayLayout[to]
        add(PlanPoint(origin.endX,origin.endY))
        // Follow the footbridge out of the island before rounding the lagoon.
        val island=Bay.holes[from].island
        if(island!=null) {
            for(p in listOf(island.landing,island.approach)) {
                val side=p.x.toFloat()*ATLAS_SCALE/origin.length
                add(PlanPoint(origin.endX-origin.dy*side,origin.endY+origin.dx*side))
            }
            add(PlanPoint(301f,202f))
            add(PlanPoint(290f,201f))
        }
        if(from==8) add(PlanPoint(194f,233f)) // clubhouse at the turn
        add(PlanPoint(target.x,target.y))
    }
    val metres=points.zipWithNext { a,b ->
        hypot((b.x-a.x).toDouble(),(b.y-a.y).toDouble()) / ATLAS_SCALE
    }.sum()
    val steps=WalkLeg(metres).required
}

val teeWalks=List(Bay.holes.lastIndex) { TeeWalk(it) }

// A separate practice hole has a negative token. Finishing 18 closes the
// round and never sells another trip to the first tee.
fun Round.teeWalk():TeeWalk? =
    if(id>0 && stage==Stage.WON) teeWalks.getOrNull(holeIndex) else null
