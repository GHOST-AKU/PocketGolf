package golf

import kotlin.math.*

// Only the walking deck connects the two dry components of an island hole.
// Both abutments overlap solid ground so visibility edges need no tolerances.
data class Islet(val bank:Oval, val approach:V, val landing:V, val halfWidth:Double) {
    init { require(approach.y==landing.y && approach.x<landing.x && landing in bank) }
    fun onDeck(x:Double,y:Double)=x in approach.x..landing.x && abs(y-landing.y)<=halfWidth
}

enum class Bank { COVE, PAN, QUAY, SHELL, CRESCENT, LAGOON, BUNKER }

// Local metres. The same closed footprint drives the map, ground, shot and walker.
data class Oval(val x:Double, val y:Double, val rx:Double, val ry:Double,
                val bend:Double=if(x<0) -.17 else .17,
                val style:Bank=Bank.COVE, val level:Double?=null, val islet:Islet?=null) {
    private val skew=when(style) {
        Bank.COVE -> 1.25*bend
        Bank.LAGOON -> 1.55*bend
        Bank.BUNKER -> .88*bend
        else -> 0.0
    }
    // Bounded harmonics preserve a single, navigable shore. Vary the inlets
    // and finger bunkers without rotating the physics out of the map.
    private val aspect=sin(x*.171+y*.077)
    private val bay=cos(y*.051-x*.147)
    private val hand=if(bend<0) -1.0 else 1.0
    private fun radius(c:Double,s:Double):Double {
        val ss=s*s
        return when(style) {
            Bank.LAGOON -> 1.0 + .071*aspect*(1-2*ss) + .092*hand*(3-4*ss)*s +
                .053*bay*(1-8*ss+8*ss*ss) + .025*c*(1-12*ss+16*ss*ss)
            Bank.BUNKER -> 1.0 + (.105+.046*aspect)*hand*c*(1-4*ss) +
                .068*bay*(3-4*ss)*s - .055*(1-8*ss+8*ss*ss) + .045*s
            Bank.CRESCENT -> 1.0
            Bank.COVE -> 1+bend*(3-4*ss)*s+abs(bend)*.41*(5-20*ss+16*ss*ss)*s
            Bank.PAN -> (c.pow(10)+s.pow(10)).pow(-.1)
            Bank.QUAY -> (c.pow(6)+s.pow(6)).pow(-1.0/6)*(1+bend*s)
            Bank.SHELL -> 1+.11*cos(7*atan2(s,c))+.12*s
        }
    }
    fun point(t:Double,scale:Double=1.0):V {
        val s=sin(t)
        val c=cos(t)
        val r=radius(c,s)*scale
        val warp=if(style==Bank.CRESCENT) bend*r*r*s*s else 0.0
        return V(x+rx*(r*(c+skew*s)+warp),y+ry*r*s)
    }
    val outline=List(97) { point((it%96)*PI/48) }
    private val left=outline.minOf { it.x }
    private val right=outline.maxOf { it.x }
    private val bottom=outline.minOf { it.y }
    private val top=outline.maxOf { it.y }

    // Signed radial distance in short-axis metres. Used for smooth banks,
    // sloped bunker floors and aprons. Far-away queries avoid trigonometry.
    fun bankDistance(px:Double,py:Double):Double {
        val s=(py-y)/ry
        val c=(px-x)/rx-skew*s-if(style==Bank.CRESCENT) bend*s*s else 0.0
        val r=sqrt(s*s+c*c)
        val scale=min(rx,ry)
        if(r<1e-8) return -scale
        if((r-1.6)*scale>32) return 33.0
        return (r/radius(c/r,s/r)-1)*scale
    }

    // Negative only inside the basin. A deck has water below it, an island does not.
    fun waterDistance(px:Double,py:Double):Double {
        val outer=bankDistance(px,py)
        val island=islet ?: return outer
        return max(outer,-island.bank.bankDistance(px,py))
    }
    fun near(px:Double,py:Double,pad:Double=0.0) =
        px>=left-pad && px<=right+pad && py>=bottom-pad && py<=top+pad

    operator fun contains(p:V):Boolean {
        if(!near(p.x,p.y,.01*max(rx,ry))) return false
        if(islet?.onDeck(p.x,p.y)==true) return false
        return waterDistance(p.x,p.y)<0
    }

    fun crosses(a:V,b:V):Boolean {
        if(max(a.x,b.x)<left || min(a.x,b.x)>right || max(a.y,b.y)<bottom || min(a.y,b.y)>top) return false
        if(islet!=null) {
            if(islet.onDeck(a.x,a.y) && islet.onDeck(b.x,b.y)) return false
            val onA=a in islet.bank
            val onB=b in islet.bank
            if(onA || onB) return !(onA && onB) // convex island
            if(a.x>islet.approach.x && islet.onDeck(a.x,a.y) ||
                b.x>islet.approach.x && islet.onDeck(b.x,b.y)) return true
        }
        fun side(p:V,q:V,r:V)=(q.x-p.x)*(r.y-p.y)-(q.y-p.y)*(r.x-p.x)
        for (i in 1..outline.lastIndex) {
            val p=outline[i-1]
            val q=outline[i]
            if (side(a,b,p)*side(a,b,q)<=0 && side(p,q,a)*side(p,q,b)<=0) return true
        }
        return a in this
    }
}
