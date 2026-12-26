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
    val lakes: List<Oval>, val traps: List<Oval>, val tactic: String, val contour:GreenContour=GreenContour(0.0,0.0,1.0)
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
            "先取两湖之间的球道，再用 7 号铁向右侧宽处过渡。左吹风会带偏落点，第三杆留意旗前沙坑。"),

        coast("松风岭",4,372,GreenContour(20.0,.008,4.0),V(1.5,2.2),V(-.008,.003),
            cuts(90,12,30, 185,28,37, 264,18,20, 323,-5,24),
            emptyList(),features(-14,184,12,18, 47,245,11,20, -22,318,8,14, 15,361,7,9),
            "松林夹道，先走右半边。第二杆瞄准果岭左缘，避开右前方的沙坑。"),
        coast("白帆港",4,348,GreenContour(70.0,-.006,5.0),V(-2.5,-2.1),V(.004,-.011),
            cuts(80,-4,22, 163,-28,29, 232,-23,34, 302,9,23),
            features(41,181,48,64),features(-49,223,12,9, -19,338,7,8, 10,365,9,6),
            "球道先左后右，湖面伸到中线。开球取左岸，第二杆越过湖尾。"),
        coast("鹭岛",3,148,GreenContour(-35.0,-.009,3.5),V(2.0,.5),V(-.006,-.008),
            cuts(38,-9,21, 82,-24,16, 121,-9,20),
            features(16,84,29,30),features(-18,140,7,8, 14,160,8,6),
            "短洞横风向右。用铁杆越过水面，落点留在旗前，或分两杆沿左岸绕行。"),
        coast("长汀",5,512,GreenContour(0.0,.007,6.0),V(.9,3.5),V(.009,.004),
            cuts(90,5,28, 204,31,32, 286,16,29, 351,-25,25, 434,-22,33, 477,0,23),
            features(-50,194,44,60, 52,369,49,57),
            features(56,222,10,18, -8,294,11,9, -55,411,9,18, 18,499,8,9, -14,523,6,7),
            "顺风长洞。右岸开球后转向左汀，沿两湖之间的斜线分三段攻旗。"),
        coast("风车丘",4,394,GreenContour(45.0,.012,3.8),V(-4.1,1.3),V(.012,-.002),
            cuts(75,-12,24, 166,-25,32, 239,-38,33, 309,-15,25, 355,6,21),
            emptyList(),features(4,162,13,19, -65,211,11,13, -6,268,9,16, 0,365,10,6, -17,396,6,9),
            "左吹风把球送向弯道外侧。避开左边沙坑，进攻时从旗前沙坑右侧切入。"),
        coast("归航",4,382,GreenContour(-60.0,-.008,5.5),V(1.8,-3.0),V(-.007,.008),
            cuts(120,18,38, 199,5,31, 260,-12,20, 317,-30,28, 359,-7,19),
            features(33,309,43,41),features(-31,167,10,16, 34,224,8,17, -18,373,7,8),
            "前九洞收官。逆风中把开球留在中路，第二杆可越湖直攻，也可沿左岸过渡。"),
        coast("灯塔岬",4,365,GreenContour(12.0,.009,4.5),V(-1.1,2.0),V(.008,.005),
            cuts(76,-12,26, 165,-36,29, 213,-31,36, 287,11,27, 332,9,20),
            features(46,148,47,61),features(-52,211,11,11, -4,270,8,12, 19,362,7,10),
            "面向灯塔，从左侧高地起步。瞄准第二片宽球道，给右侧果岭沙坑留出余地。"),
        coast("盐田",5,528,GreenContour(90.0,-.007,3.0),V(3.0,-1.8),V(-.01,-.004),
            cuts(90,12,29, 206,37,35, 295,12,24, 373,-27,30, 446,-5,24, 486,18,22),
            features(-39,195,53,59, 46,360,54,46),
            features(61,232,10,17, -14,301,9,13, -53,394,10,9, -18,473,12,16, 13,516,8,7),
            "右风贯穿盐田。开球沿右侧宽道，下一杆向左穿过两片水塘之间的缺口。"),
        coast("贝壳滩",3,119,GreenContour(-20.0,-.005,6.0),V(-2.8,.7),V(.006,.006),
            cuts(32,0,19, 68,8,25, 93,4,16),
            emptyList(),features(-14,80,7,11, 18,101,6,9, -14,115,6,7, 4,135,10,5),
            "三个沙坑围住入口。右半边留有滚动空间，选短铁杆顺风送上果岭。"),
        coast("潮门",4,417,GreenContour(35.0,.011,3.2),V(1.7,2.8),V(-.012,.003),
            cuts(99,16,32, 179,6,32, 233,0,21, 302,-19,33, 366,-14,20),
            features(-73,211,50,48, 75,215,51,53),
            features(29,165,9,12, -42,319,12,15, 9,395,8,8, -16,418,7,8),
            "两侧水面把落球区收成窄门。用铁杆停在门前，或沿中线通过，别贴水边。"),
        coast("橘林坡",4,339,GreenContour(-42.0,.009,4.8),V(-1.1,-2.4),V(.01,-.008),
            cuts(78,15,29, 152,36,24, 215,41,34, 278,11,21, 313,0,21),
            emptyList(),features(3,150,14,26, 17,202,12,14, 56,243,11,12, -12,319,8,8, 18,340,7,9),
            "右狗腿洞。第一杆绕开内侧连续沙坑，第二杆朝果岭中间打，推杆留意右坡。"),
        coast("北回流",5,546,GreenContour(65.0,-.012,4.2),V(-3.3,2.1),V(.006,-.009),
            cuts(86,-21,31, 187,-40,37, 261,-13,23, 338,38,31, 422,20,32, 487,-12,24),
            features(44,171,53,56, -41,352,55,64, 55,481,37,30),
            features(-67,225,11,17, 17,280,10,12, 59,391,11,20, -30,453,10,16, 10,530,6,7),
            "全场最长的一洞。先左、再右、再回中线。第二杆站稳在右岸，给第三杆留出直线。"),
        coast("静水湾",3,172,GreenContour(5.0,-.006,5.4),V(.5,-1.6),V(-.005,.009),
            cuts(51,19,25, 100,28,21, 135,14,22),
            features(-19,100,35,36),features(30,123,7,10, 17,166,8,6, -10,186,9,6),
            "水面守住旗前。可用长杆直接越水，也可先打到右岸，绕开岸边沙坑。"),
        coast("海崖",4,401,GreenContour(-15.0,.012,3.6),V(4.0,-1.2),V(-.006,-.01),
            cuts(70,9,30, 158,13,28, 214,-5,39, 294,-37,23, 347,-28,28),
            features(35,298,50,64),features(-15,135,11,14, -45,207,12,13, -52,318,8,12, 13,388,7,9),
            "强风把球推向右岸。沿左半边出发，进攻果岭时为风偏留足空间。"),
        coast("暮港",4,392,GreenContour(48.0,-.01,4.0),V(-1.4,1.8),V(.007,.005),
            cuts(84,-7,31, 169,-28,29, 219,-17,34, 275,17,29, 333,26,24, 367,4,18),
            features(55,166,56,53, -43,326,48,38),
            features(-54,193,11,14, -9,253,12,8, 50,300,9,16, 19,375,7,8, -17,397,7,9),
            "终点在会所前。第一杆取左侧宽地，第二杆从右岸接近，避免切进左侧的港湾。")
    )
    val length = holes.sumOf { it.length.toInt() }
    val par = holes.sumOf { it.par }

    // Each triple is a fairway station in metres (distance, offset, half width).
    private fun cuts(vararg xyz:Int) = xyz.toList().chunked(3).map {
        Cut(it[0].toDouble(),it[1].toDouble(),it[2].toDouble())
    }
    private fun features(vararg xywh:Int) = xywh.toList().chunked(4).map {
        Oval(it[0].toDouble(),it[1].toDouble(),it[2].toDouble(),it[3].toDouble())
    }
    private fun coast(name:String,par:Int,metres:Int,contour:GreenContour,wind:V,slope:V,stations:List<Cut>,
                      lakes:List<Oval>,traps:List<Oval>,strategy:String):Hole {
        val d=metres.toDouble()
        val width=if(par==3) 80.0 else if(par==4) 133.0 else 148.0
        // Off-centre pins give the player a choice of bail-out side.
        val green=when(name) {
            "松风岭" -> Oval(-4.0,d-1,17.5,12.0,-.11)
            "白帆港" -> Oval(3.5,d,15.0,16.0,.16)
            "鹭岛" -> Oval(1.5,d+2,12.0,12.0,-.12)
            "长汀" -> Oval(-3.0,d-4,17.0,19.0,.085)
            "风车丘" -> Oval(4.0,d,19.0,11.0,-.16)
            "归航" -> Oval(2.0,d+2,16.5,13.0,.20)
            "灯塔岬" -> Oval(-4.0,d+3,17.0,13.5,-.14)
            "盐田" -> Oval(-1.0,d-5,15.0,20.0,.10)
            "贝壳滩" -> Oval(1.0,d,11.5,12.0,.08)
            "潮门" -> Oval(-2.0,d+3,16.0,13.0,-.19)
            "橘林坡" -> Oval(-3.0,d+2,17.5,12.0,-.06)
            "北回流" -> Oval(-2.0,d,18.0,14.0,.17)
            "静水湾" -> Oval(-2.0,d-2,12.0,15.0,-.21)
            "海崖" -> Oval(-5.0,d+2,18.0,13.0,-.14)
            else -> Oval(-1.5,d,16.0,15.0,.095)
        }
        return Hole(name,par,d,width,wind,slope,green,
            listOf(Cut(-8.0,0.0,13.0))+stations+Cut(d+4,0.0,16.0),lakes,traps,strategy,contour)
    }
}
