package golf

import kotlin.math.*

enum class Lie(val label: String, val drag: Double, val bounce: Double, val retention: Double) {
    TEE("发球台",2.6,.18,.57), FAIRWAY("球道",2.6,.18,.57),
    ROUGH("长草",4.6,.10,.38), SAND("沙坑",8.5,.035,.15),
    GREEN("果岭",1.35,.18,.57), WATER("落水",0.0,0.0,0.0), OUT("出界",0.0,0.0,0.0);
    val penalty get() = this == WATER || this == OUT
}

// Local metres, +Y points from tee to cup. The renderer uses the same banks and cuts.
// A lobed shoreline with a shared, closed polygon for drawing, lie checks and
// path visibility. Use a bounding box to make most physics queries cheap.
data class Oval(val x: Double,val y: Double,val rx: Double,val ry: Double,
                val bend: Double = if (x<0) -.17 else .17) {
    fun point(t: Double, scale: Double=1.0): V {
        val s=sin(t)
        val c=cos(t)
        val radius = (1 + bend*sin(3*t) + abs(bend)*.41*sin(5*t))*scale
        return V(x+rx*(radius*c+bend*s*1.25),y+ry*radius*s)
    }
    val outline = List(97) { point((it%96)*PI/48) }
    private val left=outline.minOf { it.x }
    private val right=outline.maxOf { it.x }
    private val bottom=outline.minOf { it.y }
    private val top=outline.maxOf { it.y }

    operator fun contains(p: V): Boolean {
        if (p.x !in left..right || p.y !in bottom..top) return false
        var inside=false
        for (i in 1..outline.lastIndex) {
            val a=outline[i-1]
            val b=outline[i]
            if ((a.y>p.y)!=(b.y>p.y) && p.x<a.x+(p.y-a.y)*(b.x-a.x)/(b.y-a.y)) inside=!inside
        }
        return inside
    }
    fun crosses(a: V,b: V): Boolean {
        if (max(a.x,b.x)<left || min(a.x,b.x)>right || max(a.y,b.y)<bottom || min(a.y,b.y)>top) return false
        fun side(p:V,q:V,r:V)=(q.x-p.x)*(r.y-p.y)-(q.y-p.y)*(r.x-p.x)
        for (i in 1..outline.lastIndex) {
            val p=outline[i-1]
            val q=outline[i]
            if (side(a,b,p)*side(a,b,q)<=0 && side(p,q,a)*side(p,q,b)<=0) return true
        }
        return a in this
    }
}

data class Cut(val y: Double, val center: Double, val half: Double)
data class Hole(
    val name: String, val par: Int, val length: Double, val width: Double,
    val wind: V, val downhill: V, val green: Oval, val cuts: List<Cut>,
    val lakes: List<Oval>, val traps: List<Oval>, val tactic: String
) {
    val cup get() = V(y=length)
    val margin get() = width*.45
    fun fairway(y: Double): Cut {
        val i = cuts.indexOfFirst { it.y >= y }
        if (i <= 0) return if (i == 0) cuts.first() else cuts.last()
        val a = cuts[i-1]
        val b = cuts[i]
        val t = (y-a.y)/(b.y-a.y)
        val f = t*t*(3-2*t)
        return Cut(y,a.center+(b.center-a.center)*f,a.half+(b.half-a.half)*f)
    }
    fun lie(p: V): Lie = when {
        abs(p.x)>width || p.y < -margin || p.y > length+margin -> Lie.OUT
        lakes.any { p in it } -> Lie.WATER
        traps.any { p in it } -> Lie.SAND
        p in green -> Lie.GREEN
        abs(p.y)<min(4.0,length*.06) && abs(p.x)<min(6.0,width*.17) -> Lie.TEE
        p.y in cuts.first().y..cuts.last().y && fairway(p.y).let { abs(p.x-it.center)<=it.half } -> Lie.FAIRWAY
        else -> Lie.ROUGH
    }

    // Visibility graph on a circumscribed polygon around each lake. Both the ledger
    // and the animated marker use its arc length. No GPS route is inferred.
    fun route(a: V,b: V): List<V> {
        fun clear(p: V,q: V) = lakes.none { it.crosses(p,q) }
        if (clear(a,b)) return listOf(a,b)
        val nodes = mutableListOf(a,b)
        for (lake in lakes) for (i in 0 until 32) {
            val point = lake.point(i*PI/16,1.065)
            if (!lie(point).penalty) nodes.add(point)
        }
        val costs = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
        val parent = IntArray(nodes.size) { -1 }
        val seen = BooleanArray(nodes.size)
        costs[0]=0.0
        while (true) {
            val i = nodes.indices.filterNot { seen[it] }.minByOrNull { costs[it] } ?: break
            if (i==1 || !costs[i].isFinite()) break
            seen[i]=true
            for (j in nodes.indices) {
                if (seen[j]) continue
                val total = costs[i]+(nodes[i]-nodes[j]).length()
                if (total<costs[j] && clear(nodes[i],nodes[j])) {
                    costs[j]=total
                    parent[j]=i
                }
            }
        }
        check(parent[1]>=0) { "No safe route between $a and $b" }
        return generateSequence(1) { parent[it].takeIf { p -> p>=0 } }.map { nodes[it] }.toList().reversed()
    }
}

object Bay {
    val holes = listOf(
        Hole("初潮",3,30.0,24.0,V(),V(y=.045/9.81),Oval(0.0,30.0,10.0,10.0,.09),
            listOf(Cut(-4.0,0.0,11.0),Cut(7.0,0.0,8.0),Cut(17.0,-2.0,8.0),Cut(28.0,0.0,11.0)),
            listOf(Oval(16.0,14.0,8.0,6.7,0.0)),
            listOf(Oval(-10.4,9.0,2.4,3.6),Oval(-11.2,24.0,2.3,4.0),Oval(8.7,21.0,3.1,1.7)),
            "短切送上果岭，留一记轻推。右侧临水，先沿中线试一杆。"),
        Hole("月牙湾",4,286.0,108.0,V(3.2,-1.4),V(.008,-.005),Oval(0.0,286.0,16.0,14.0),
            listOf(Cut(-9.0,0.0,13.0),Cut(73.0,-10.0,28.0),Cut(161.0,-36.0,25.0),
                Cut(207.0,-32.0,28.0),Cut(266.0,-5.0,19.0),Cut(292.0,0.0,17.0)),
            listOf(Oval(39.0,172.0,55.0,53.0,.16)),
            listOf(Oval(-65.0,162.0,9.0,15.0),Oval(-12.0,232.0,11.0,7.0),
                Oval(-17.0,275.0,6.0,8.0),Oval(16.0,296.0,7.0,6.0)),
            "右侧湖湾切入球道。开球向左约 12°，瞄准湖岸左侧的宽草地，再用铁杆攻旗。"),
        Hole("双礁",5,454.0,139.0,V(-4.0,1.8),V(-.009,.006),Oval(0.0,454.0,17.0,15.0),
            listOf(Cut(-12.0,0.0,15.0),Cut(92.0,-12.0,35.0),Cut(187.0,7.0,33.0),
                Cut(273.0,47.0,25.0),Cut(346.0,31.0,35.0),Cut(420.0,0.0,23.0),Cut(459.0,0.0,20.0)),
            listOf(Oval(79.0,129.0,51.0,57.0),Oval(-53.0,276.0,73.0,64.0,.115)),
            listOf(Oval(-30.0,192.0,13.0,10.0),Oval(76.0,283.0,9.0,17.0),
                Oval(3.0,378.0,14.0,10.0),Oval(16.0,440.0,6.0,9.0),Oval(-19.0,455.0,6.0,7.0)),
            "先取两湖之间的球道，再用 7 号铁向右侧宽处过渡。左吹风会带偏落点，第三杆留意旗前沙坑。")
    )
}
