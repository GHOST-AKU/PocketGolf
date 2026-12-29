package golf

import kotlin.math.*

// Hand-placed terrain. The z datum belongs to each hole, distances and heights
// are metres. Positive y points to the pin. No random seed or par selects a slope.
enum class Site(val title:String, val difficulty:Int, val signature:String, val openingDegrees:Int) {
    TIDE("初潮",1,"低潮浅滩",0),
    CRESCENT("月牙湾",2,"弯月左岸",-12),
    REEFS("双礁",3,"双礁夹道",2),
    PINES("松风岭",3,"翻越松脊",8),
    SAIL("白帆港",2,"帆库背风坡",-10),
    ISLE("鹭岛",4,"环湖岛果岭",-2),
    SPIT("长汀",3,"双岸沙洲",6),
    MILL("风车丘",4,"风车高台",-10),
    RETURN("归航",3,"下坡入港",-4),
    BEACON("灯塔岬",4,"岬角盲坡",-14),
    SALT("盐田",3,"阶梯盐池",9),
    SHELL("贝壳滩",2,"贝壳碗坡",2),
    LOCK("潮门",5,"双闸窄道",0),
    GROVE("橘林坡",3,"果园狗腿",17),
    CURRENT("北回流",5,"逆折河谷",-7),
    MIRROR("静水湾",2,"镜湖缓坡",5),
    CLIFF("海崖",5,"悬崖落差",-6),
    CLUB("暮港",4,"会所双湾",-8)
}

val Hole.district:String get() = when(site) {
    Site.TIDE, Site.CRESCENT, Site.REEFS -> "潮间湿地"
    Site.PINES, Site.MILL, Site.GROVE -> "林地丘陵"
    Site.SAIL, Site.RETURN, Site.CLUB -> "帆船港"
    Site.ISLE, Site.SPIT, Site.SHELL -> "海岛沙洲"
    Site.SALT, Site.LOCK, Site.CURRENT, Site.MIRROR -> "内海水道"
    Site.BEACON, Site.CLIFF -> "悬崖海岸"
}

internal fun smooth(t:Double):Double = when {
    t<=0.0 -> 0.0
    t>=1.0 -> 1.0
    else -> t*t*(3-2*t)
}

// A plateau step has two horizontal tangents. Shear offsets its crest across
// the fairway. Domes have compact support and a continuous first derivative.
private class Land {
    private fun interface Form { fun at(x:Double,y:Double):Double }
    private val forms=mutableListOf<Form>()
    fun terrace(start:Int, end:Int, rise:Double, shear:Double=0.0) {
        forms.add { x,y -> rise*smooth((y+shear*x-start)/(end-start)) }
    }
    fun dome(x0:Int,y0:Int,rx:Int,ry:Int,rise:Double,slant:Double=0.0) {
        forms.add { x,y ->
            val u=(x-x0+(y-y0)*slant)/rx
            val v=(y-y0)/ry
            val k=1-u*u-v*v
            if(k>0) rise*k*k else 0.0
        }
    }
    fun height(x:Double,y:Double):Double {
        var z=0.0
        for (i in forms.indices) z+=forms[i].at(x,y)
        return z
    }

    // Ridges, swales and saddles on the putting surface. Specify orientation
    // and signed edge gradients along two perpendicular axes.
    private var ux=1.0
    private var uy=0.0
    private var bendU=0.0
    private var bendV=0.0
    fun breakAt(degrees:Int,along:Double,across:Double) {
        ux=cos(Math.toRadians(degrees.toDouble()))
        uy=sin(Math.toRadians(degrees.toDouble()))
        bendU=along
        bendV=across
    }
    fun putting(x:Double,y:Double):Double {
        val u=ux*x+uy*y
        val v=ux*y-uy*x
        return bendU*(sqrt(25+u*u)-5)+bendV*(sqrt(25+v*v)-5)
    }
}

private fun sculpt(site:Site)=Land().apply {
    when(site) {
        Site.TIDE -> {
            dome(-12,12,10,16,1.4)
            dome(14,24,9,11,.85)
        }
        Site.CRESCENT -> {
            dome(-68,145,57,114,5.5,.08)
            dome(-28,242,52,57,-1.7)
            terrace(185,275,2.8,-.45)
            breakAt(-38,.005,-.003)
        }
        Site.REEFS -> {
            dome(29,147,43,71,3.0,-.25)
            dome(-12,293,52,109,5.1,.30)
            terrace(340,445,3.4,.28)
            breakAt(27,-.004,.006)
        }
        Site.PINES -> {
            terrace(10,180,17.0,.23)
            terrace(211,342,-10.0,.38)
            dome(-29,198,72,122,10.0,-.1)
            dome(75,250,38,94,6.0)
            breakAt(65,.014,-.004)
        }
        Site.SAIL -> {
            terrace(0,118,-7.0,-.3)
            dome(-62,217,64,90,5.2,-.25)
            dome(10,313,49,54,2.2)
            breakAt(12,-.005,.010)
        }
        Site.ISLE -> {
            terrace(5,94,-9.5,-.3)
            dome(-38,63,39,68,4.5)
            dome(43,15,40,74,5.0)
            breakAt(46,.009,.008)
        }
        Site.SPIT -> {
            terrace(25,128,4.3,.5)
            dome(37,199,52,138,4.4,.12)
            dome(3,280,60,61,-2.9)
            dome(-40,391,49,117,6.0,-.15)
            breakAt(95,.010,-.009)
        }
        Site.MILL -> {
            terrace(43,193,11.0,-.25)
            dome(8,223,94,110,12.0,-.3)
            terrace(252,374,-15.0,-.2)
            dome(-66,319,54,78,-4.0)
            breakAt(121,-.012,.002)
        }
        Site.RETURN -> {
            terrace(30,235,-15.0,-.26)
            dome(21,138,76,80,6.0,.36)
            dome(-65,287,58,91,7.0)
            terrace(307,378,2.0)
            breakAt(-18,.007,.012)
        }
        Site.BEACON -> {
            terrace(15,124,9.5,-.2)
            dome(-46,187,83,119,8.0,.2)
            terrace(198,277,-8.5,.27)
            terrace(281,361,6.0,-.51)
            breakAt(10,-.011,-.006)
        }
        Site.SALT -> {
            terrace(54,118,-4.0)
            terrace(239,312,-5.0,.3)
            terrace(410,490,3.5,-.25)
            dome(-45,420,46,71,2.5)
            breakAt(90,.013,-.003)
        }
        Site.SHELL -> {
            dome(0,67,58,72,6.4)
            dome(0,117,36,40,-1.9)
            dome(-25,83,21,44,3.2)
            dome(30,104,26,42,2.35)
            breakAt(0,.017,.014)
        }
        Site.LOCK -> {
            terrace(39,196,-12.0)
            terrace(240,326,10.5,-.28)
            dome(-31,336,50,66,-4.4)
            dome(22,91,63,69,5.0)
            breakAt(52,.012,-.013)
        }
        Site.GROVE -> {
            terrace(17,169,13.0,.6)
            dome(-24,183,96,148,10.0,-.22)
            terrace(204,319,-11.5,-.56)
            breakAt(-30,.014,.002)
        }
        Site.CURRENT -> {
            terrace(0,170,-13.0,-.6)
            terrace(178,270,7.0,.42)
            terrace(290,401,-11.5,.4)
            terrace(402,510,10.0,-.3)
            dome(-59,160,48,111,6.7)
            dome(60,365,50,107,7.3)
            breakAt(-55,-.013,.014)
        }
        Site.MIRROR -> {
            terrace(12,107,-4.0,.13)
            dome(45,110,45,87,3.7,-.29)
            terrace(118,164,1.8,-.2)
            breakAt(22,.005,.007)
        }
        Site.CLIFF -> {
            terrace(8,143,12.0,-.47)
            terrace(137,249,-29.0,.21)
            terrace(265,347,-7.0,.34)
            dome(-74,235,87,130,7.0,-.3)
            dome(-44,339,63,73,4.5)
            breakAt(35,-.014,.008)
        }
        Site.CLUB -> {
            terrace(27,148,-7.0,.6)
            dome(-46,154,62,88,5.7)
            dome(-3,244,91,89,5.7,-.46)
            terrace(275,356,-5.0,-.7)
            terrace(342,389,3.2)
            breakAt(74,.009,-.013)
        }
    }
}

// Continuous world height shared by physics, cartography, the camera and props.
// A lake has a single horizontal water surface. Banks blend into the land outside it.
internal class Elevation(private val hole:Hole) {
    private val land=sculpt(hole.site)
    private val pinLand=land.height(0.0,hole.length)
    private val pools=DoubleArray(hole.lakes.size) { i ->
        val o=hole.lakes[i]
        o.level ?: (raw(o.x,o.y)-.9)
    }
    private fun raw(x:Double,y:Double) = land.height(x,y)-hole.downhill.x*x-hole.downhill.y*y

    fun level(index:Int) = pools[index]
    private val depths=DoubleArray(hole.traps.size) {
        val o=hole.traps[it]
        (.23+.064*min(o.rx,o.ry)).coerceAtMost(1.16)
    }
    // The deck follows its two abutments. Physics samples the walking surface,
    // the mesh builder can separately sample the water underneath it.
    private val deck by lazy {
        val i=requireNotNull(hole.island)
        val water=pools[hole.lakes.indexOfFirst { it.islet!=null }]
        val a=dry(i.approach.x,i.approach.y)
        val b=dry(i.landing.x,i.landing.y)
        doubleArrayOf(a,b,max(max(a,b),water+.57))
    }
    fun deckAt(x:Double):Double {
        val i=requireNotNull(hole.island)
        val t=((x-i.approach.x)/(i.landing.x-i.approach.x)).coerceIn(0.0,1.0)
        val points=deck
        return points[0]+(points[1]-points[0])*t+4*t*(1-t)*(points[2]-(points[0]+points[1])*.5)
    }

    fun at(x:Double,y:Double):Double = if(hole.island?.onDeck(x,y)==true) deckAt(x) else dry(x,y)

    fun dry(x:Double,y:Double):Double {
        var ground=raw(x,y)
        val apron=hole.green.bankDistance(x,y)
        if(apron<20) {
            val green=pinLand-hole.downhill.x*x-hole.downhill.y*y+land.putting(x,y-hole.length)
            val t=smooth(apron/if(hole.site==Site.ISLE) 6.0 else 20.0)
            ground=green+(ground-green)*t
        }
        for(i in hole.lakes.indices) {
            val lake=hole.lakes[i]
            val width=min(27.0,min(lake.rx,lake.ry)*.73)
            if(!lake.near(x,y,width*2)) continue
            val shore=lake.waterDistance(x,y)
            if(shore<=0) return pools[i]
            val inside=lake.islet!=null && lake.bankDistance(x,y)<0
            val reach=if(inside) 4.0 else width
            if(shore>=reach) continue
            val level=pools[i]
            // A small wet margin, a defined lip, then a shoulder that joins the
            // original slope with zero change of grade at the outer boundary.
            val masonry=lake.style==Bank.PAN || lake.style==Bank.QUAY
            val shelf=when {
                inside -> .54
                masonry -> .68
                else -> min(.70,reach*.065)
            }
            val lip=if(masonry) .88 else min(reach*.4,2.1)
            val bank=level+shelf*smooth(shore/lip)
            val blend=smooth(shore/reach)*smooth(shore/reach)
            val weight=if(apron<=0) 0.0 else smooth(apron/min(10.0,shore*1.35))
            ground+=(bank-ground)*(1-blend)*weight
        }
        for(i in hole.traps.indices) {
            val sand=hole.traps[i]
            if(!sand.near(x,y,1.5)) continue
            val rim=sand.bankDistance(x,y)
            val span=min(sand.rx,sand.ry)
            val lip=min(1.05,span*.24)
            if(rim>lip) continue
            val depth=depths[i]
            val face=((y-sand.y)/sand.ry).coerceIn(-1.0,1.0)
            // Raised sod, a steeper face toward the flag, and a shallow bowl
            // on the bottom. Retain the local downhill direction on the sand.
            val crest=depth*.15*(1+.42*face)
            val cut=smooth(-rim/(span*(.56-.17*face)))
            val floor=depth*(.86+.14*smooth(-rim/span))
            ground+=crest*(1-smooth(max(0.0,rim)/lip))*(1-cut)-cut*floor
        }
        return ground
    }
}

fun Hole.height(x:Double,y:Double)=elevation.at(x,y)
fun Hole.height(p:V)=height(p.x,p.y)
fun Hole.world(p:V)=V(p.x,p.y,height(p)+p.z)
fun Hole.bedHeight(x:Double,y:Double)=elevation.dry(x,y)
fun Hole.waterLevel(index:Int)=elevation.level(index)
fun Hole.deckHeight(x:Double)=elevation.deckAt(x)
fun Hole.slopeAt(p:V):V {
    // Negative gradient at ball scale, in metres per metre.
    val e=.05
    return V((height(p.x-e,p.y)-height(p.x+e,p.y))/(2*e),
        (height(p.x,p.y-e)-height(p.x,p.y+e))/(2*e))
}
fun Hole.normalAt(p:V)=slopeAt(p).copy(z=1.0).unit()
