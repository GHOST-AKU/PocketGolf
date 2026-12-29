package golf

import kotlin.math.*

enum class Lie(val label: String, val drag: Double, val bounce: Double, val retention: Double) {
    TEE("发球台",2.6,.18,.57), FAIRWAY("球道",2.6,.18,.57),
    ROUGH("长草",4.6,.10,.38), SAND("沙坑",8.5,.035,.15),
    GREEN("果岭",1.35,.18,.57), BRIDGE("栈桥",1.8,.42,.68), WATER("落水",0.0,0.0,0.0), OUT("出界",0.0,0.0,0.0);
    val penalty get() = this == WATER || this == OUT
}

data class Cut(val y: Double, val center: Double, val half: Double)
data class Hole(
    val site: Site, val par: Int, val length: Double, val width: Double,
    val wind: V, val downhill: V, val green: Oval, val cuts: List<Cut>,
    val lakes: List<Oval>, val traps: List<Oval>, val tactic: String
) {
    val name get()=site.title
    internal val elevation by lazy { Elevation(this) }
    val island=lakes.firstNotNullOfOrNull { it.islet }
    val scenery by lazy { Scenery(this) }
    val cup get() = V(y=length)
    val margin get() = if(site==Site.ISLE) 64.0 else width*.45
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
        island?.onDeck(p.x,p.y)==true -> Lie.BRIDGE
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
        fun clear(p: V,q: V) = lakes.none { it.crosses(p,q) } && scenery.walkable(p,q)
        if (clear(a,b)) return listOf(a,b)
        val nodes = mutableListOf(a,b)
        island?.let { nodes.add(it.approach); nodes.add(it.landing) }
        nodes.addAll(scenery.waypoints)
        for (lake in lakes) for (i in 0 until 32) {
            val outer=lake.point(i*PI/16,1.065)
            val point=V(outer.x.coerceIn(-width,width),outer.y.coerceIn(-margin,length+margin))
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
    const val CONTENT_ID="tide-bay"
    const val VERSION=103
    val holes = listOf(
        Hole(Site.TIDE,3,30.0,24.0,V(),V(y=.045/9.81),Oval(0.0,30.0,10.0,10.0,.09),
            listOf(Cut(-4.0,0.0,11.0),Cut(7.0,0.0,8.0),Cut(17.0,-2.0,8.0),Cut(28.0,0.0,11.0)),
            listOf(Oval(16.0,14.0,8.0,6.7,.025,Bank.LAGOON,-.55)),
            listOf(Oval(-10.4,9.0,2.4,3.6,style=Bank.BUNKER),Oval(-11.2,24.0,2.3,4.0,style=Bank.BUNKER),Oval(8.7,21.0,3.1,1.7,style=Bank.BUNKER)),
            "两侧小沙丘护住浅滩。用短切杆沿中线送上果岭，再轻推收尾。"),
        Hole(Site.CRESCENT,4,286.0,108.0,V(3.2,-1.4),V(.008,-.005),Oval(0.0,286.0,16.0,14.0),
            listOf(Cut(-9.0,0.0,13.0),Cut(73.0,-10.0,28.0),Cut(161.0,-36.0,25.0),
                Cut(207.0,-32.0,28.0),Cut(266.0,-5.0,19.0),Cut(292.0,0.0,17.0)),
            listOf(Oval(50.0,172.0,36.0,63.0,-1.58,Bank.CRESCENT,-1.4)),
            listOf(Oval(-65.0,162.0,9.0,15.0,style=Bank.BUNKER),Oval(-12.0,232.0,11.0,7.0,style=Bank.BUNKER),
                Oval(-17.0,275.0,6.0,8.0,style=Bank.BUNKER),Oval(16.0,296.0,7.0,6.0,style=Bank.BUNKER)),
            "开球向左约 12° 沿月牙岸线前进。左边高坡会把球送回湾内，别贪右侧近路。"),
        Hole(Site.REEFS,5,454.0,139.0,V(-4.0,1.8),V(-.009,.006),Oval(0.0,454.0,17.0,15.0),
            listOf(Cut(-12.0,0.0,15.0),Cut(92.0,-12.0,35.0),Cut(187.0,7.0,33.0),
                Cut(273.0,40.0,32.0),Cut(346.0,31.0,35.0),Cut(420.0,0.0,23.0),Cut(459.0,0.0,20.0)),
            listOf(Oval(79.0,129.0,51.0,57.0,style=Bank.LAGOON,level=-1.2),Oval(-53.0,276.0,73.0,64.0,.115,Bank.LAGOON,level=-3.2)),
            listOf(Oval(-30.0,192.0,13.0,10.0,style=Bank.BUNKER),Oval(76.0,283.0,9.0,17.0,style=Bank.BUNKER),
                Oval(3.0,378.0,14.0,10.0,style=Bank.BUNKER),Oval(16.0,440.0,6.0,9.0,style=Bank.BUNKER),Oval(-19.0,455.0,6.0,7.0,style=Bank.BUNKER)),
            "两块黑礁分守水口。第一杆打向两礁之间，第二杆向右登上台地，再顺风攻旗。"),

        coast(Site.PINES,4,372,V(1.5,2.2),V(-.008,.003),
            cuts(90,12,30, 185,28,37, 264,18,20, 323,-5,24),
            emptyList(),features(-14,184,12,18, 47,245,11,20, -22,318,8,14, 15,361,7,9),
            "越过松岭才看得见下坡。走右侧宽脊，别让低飞的球钻进左侧松林。"),
        coast(Site.SAIL,4,348,V(-2.5,-2.1),V(.004,-.011),
            cuts(80,-4,22, 163,-28,29, 232,-23,34, 302,9,23),
            listOf(Oval(46.0,181.0,48.0,64.0,.12,Bank.QUAY,-8.3)),features(-49,223,12,9, -19,338,7,8, 10,365,9,6),
            "帆船停在港池中央。贴着船屋左侧开球，借右倾坡回到港口，避开白帆。"),
        coast(Site.ISLE,3,148,V(2.0,.5),V(-.006,-.008),
            cuts(38,-6,21, 70,-23,21, 96,-28,14, 126,0,16),
            listOf(Oval(0.0,148.0,48.0,43.0,.055,Bank.LAGOON,level=-9.05,
                islet=Islet(Oval(0.0,148.0,23.0,22.0,0.0),V(-53.0,148.0),V(-19.0,148.0),1.85))),
            listOf(Oval(15.0,156.0,3.2,4.4,-.09,style=Bank.BUNKER),Oval(-15.0,140.0,3.0,4.5,.08,style=Bank.BUNKER)),
            "四周都是湖。用 7 号铁略瞄左，顺落差飞上岛。求稳可先停在左岸，再用短铁越水。"),
        coast(Site.SPIT,5,512,V(.9,3.5),V(.009,.004),
            cuts(90,5,28, 204,31,32, 286,16,29, 351,-25,25, 434,-22,33, 477,0,23),
            listOf(Oval(-122.0,182.0,117.0,91.0,-.02,Bank.LAGOON,level=2.1),Oval(122.0,372.0,119.0,81.0,.02,Bank.LAGOON,level=2.1)),
            features(56,222,10,18, -8,294,11,9, -55,411,9,18, 18,499,8,9, -14,523,6,7),
            "右汀、低鞍、左汀连成细长的 S 形沙洲。随顺风分三段推进，第二杆留在两水之间。"),
        coast(Site.MILL,4,394,V(-4.1,1.3),V(.012,-.002),
            cuts(75,-12,24, 166,-25,32, 239,-38,33, 309,-15,25, 355,6,21),
            emptyList(),features(4,162,13,19, -65,211,11,13, -6,268,9,16, 0,365,10,6, -17,396,6,9),
            "风车守在上坡中段。顺风绕到左肩，再借下坡放球。直攻时要看球能否越过风车。"),
        coast(Site.RETURN,4,382,V(1.8,-3.0),V(-.007,.008),
            cuts(120,18,38, 199,5,31, 260,-12,20, 317,-30,28, 359,-7,19),
            listOf(Oval(33.0,309.0,43.0,41.0,.13,Bank.LAGOON,-18.2)),features(-31,167,10,16, 34,224,8,17, -18,373,7,8),
            "迎风沿宽坡下行。沿左岸绕开船屋，或者从开阔的中段越过港池直接攻旗。"),
        coast(Site.BEACON,4,365,V(-1.1,2.0),V(.008,.005),
            cuts(76,-12,26, 165,-36,29, 213,-31,36, 287,11,27, 332,9,20),
            listOf(Oval(46.0,148.0,47.0,61.0,.125,Bank.LAGOON,level=7.1)),features(-52,211,11,11, -4,270,8,12, 19,362,7,10),
            "灯塔脚下是反坡。第一杆停在左脊，第二杆从塔左越过凹地，落上高台。"),
        coast(Site.SALT,5,528,V(3.0,-1.8),V(-.01,-.004),
            cuts(90,12,29, 206,37,35, 295,12,24, 373,-27,30, 446,-5,24, 486,18,22),
            listOf(Oval(-42.0,195.0,54.0,53.0,0.0,Bank.PAN,-4.4),
                Oval(46.0,360.0,54.0,48.0,0.0,Bank.PAN,-8.5)),
            features(61,232,10,17, -14,301,9,13, -53,394,10,9, -18,473,12,16, 13,516,8,7),
            "两方盐池相差一层台地。顺右风走外侧，第二杆从堤间向左切，最后一段要爬坡。"),
        coast(Site.SHELL,3,119,V(-2.8,.7),V(.006,.006),
            cuts(32,0,19, 68,8,25, 93,4,16),
            emptyList(),listOf(Oval(-14.0,80.0,7.0,11.0,style=Bank.SHELL),
                Oval(18.0,101.0,6.0,9.0,style=Bank.SHELL),Oval(-14.0,115.0,6.0,7.0,style=Bank.SHELL),
                Oval(4.0,136.0,10.0,5.0,style=Bank.SHELL)),
            "扇贝沙坑圈出碗状果岭。用 9 号铁落在右前肩，利用回坡让球向洞心聚拢。"),
        coast(Site.LOCK,4,417,V(1.7,2.8),V(-.012,.003),
            cuts(99,16,32, 179,6,32, 233,0,21, 302,-19,33, 366,-14,20),
            listOf(Oval(-73.0,211.0,51.0,48.0,-.09,Bank.QUAY,-13.2),
                Oval(75.0,215.0,53.0,53.0,.09,Bank.QUAY,-13.2)),
            features(29,165,9,12, -42,319,12,15, 9,395,8,8, -16,418,7,8),
            "两座闸楼压窄落球区。铁杆先停在闸前更稳，开球攻门要留意塔身反弹。"),
        coast(Site.GROVE,4,339,V(-1.1,-2.4),V(.01,-.008),
            cuts(78,15,29, 152,36,24, 215,41,34, 278,11,21, 313,0,21),
            emptyList(),features(3,150,14,26, 17,202,12,14, 56,243,11,12, -12,319,8,8, 18,340,7,9),
            "橘林占住狗腿内角。走右侧果园外缘，借斜坡回中。低平球容易被树干挡回。"),
        coast(Site.CURRENT,5,546,V(-3.3,2.1),V(.006,-.009),
            cuts(86,-21,31, 187,-40,37, 261,-13,23, 338,38,31, 422,20,32, 487,-12,24),
            listOf(Oval(44.0,171.0,53.0,56.0,.09,Bank.LAGOON,-12.3),
                Oval(-41.0,352.0,55.0,64.0,-.17,Bank.LAGOON,-14.0),
                Oval(55.0,481.0,37.0,30.0,.19,Bank.LAGOON,-9.6)),
            features(-67,225,11,17, 17,280,10,12, 59,391,11,20, -30,453,10,16, 10,530,6,7),
            "三段水弯与两次反坡。依次瞄左、右、中，落在坡顶能看见下一段直线。"),
        coast(Site.MIRROR,3,172,V(.5,-1.6),V(-.005,.009),
            cuts(51,19,25, 100,28,21, 135,14,22),
            listOf(Oval(-19.0,100.0,35.0,36.0,-.12,Bank.LAGOON,-5.3)),features(30,123,7,10, 17,166,8,6, -10,186,9,6),
            "静湖倒映在低地。7 号铁落在右侧缓坡，再短切上果岭，也能迎风一杆越过湖心。"),
        coast(Site.CLIFF,4,401,V(4.0,-1.2),V(-.006,-.01),
            cuts(70,9,30, 158,2,33, 214,-12,39, 294,-35,27, 347,-28,28),
            listOf(Oval(112.0,327.0,111.0,53.0,.055,Bank.LAGOON,level=-20.4)),features(-15,135,11,14, -45,207,12,13, -52,318,8,12, 13,388,7,9),
            "崖顶到海湾落差超过 30 米。先贴左脊，顺陡坡攻向左岸，给横风和长滚留出空间。"),
        coast(Site.CLUB,4,392,V(-1.4,1.8),V(.007,.005),
            cuts(84,-7,31, 169,-28,29, 219,-17,34, 275,17,29, 333,26,24, 367,4,18),
            listOf(Oval(55.0,166.0,56.0,53.0,.17,Bank.LAGOON,level=-9.0),Oval(-43.0,326.0,48.0,38.0,-.09,Bank.QUAY,-13.0)),
            features(-54,193,11,14, -9,253,12,8, 50,300,9,16, 19,375,7,8, -17,397,7,9),
            "前湾向左，后湾向右。过分水岭后看准会所红顶，旗前沙坑与后方外墙之间要收住球。")
    )
    val length = holes.sumOf { it.length.toInt() }
    val par = holes.sumOf { it.par }

    // Each triple is a fairway station in metres (distance, offset, half width).
    private fun cuts(vararg xyz:Int) = xyz.toList().chunked(3).map {
        Cut(it[0].toDouble(),it[1].toDouble(),it[2].toDouble())
    }
    private fun features(vararg xywh:Int) = xywh.toList().chunked(4).map {
        Oval(it[0].toDouble(),it[1].toDouble(),it[2].toDouble(),it[3].toDouble(),style=Bank.BUNKER)
    }
    private fun coast(site:Site,par:Int,metres:Int,wind:V,slope:V,stations:List<Cut>,
                      lakes:List<Oval>,traps:List<Oval>,strategy:String):Hole {
        val d=metres.toDouble()
        val width=if(par==3) 80.0 else if(par==4) 133.0 else 148.0
        // Off-centre pins give the player a choice of bail-out side.
        val green=when(site) {
            Site.PINES -> Oval(-4.0,d-1,17.5,12.0,-.11)
            Site.SAIL -> Oval(3.5,d,15.0,16.0,.16)
            Site.ISLE -> Oval(.5,d+1,14.5,14.0,-.09)
            Site.SPIT -> Oval(-3.0,d-4,17.0,19.0,.085)
            Site.MILL -> Oval(4.0,d,19.0,11.0,-.16)
            Site.RETURN -> Oval(2.0,d+2,16.5,13.0,.20)
            Site.BEACON -> Oval(-4.0,d+3,17.0,13.5,-.14)
            Site.SALT -> Oval(-1.0,d-5,15.0,20.0,.10)
            Site.SHELL -> Oval(1.0,d,11.5,12.0,.08)
            Site.LOCK -> Oval(-2.0,d+3,16.0,13.0,-.19)
            Site.GROVE -> Oval(-3.0,d+2,17.5,12.0,-.06)
            Site.CURRENT -> Oval(-2.0,d,18.0,14.0,.17)
            Site.MIRROR -> Oval(-2.0,d-2,12.0,15.0,-.21)
            Site.CLIFF -> Oval(-5.0,d+2,18.0,13.0,-.14)
            else -> Oval(-1.5,d,16.0,15.0,.095)
        }
        return Hole(site,par,d,width,wind,slope,green,
            listOf(Cut(-8.0,0.0,13.0))+stations+Cut(d+4,0.0,16.0),lakes,traps,strategy)
    }
}
