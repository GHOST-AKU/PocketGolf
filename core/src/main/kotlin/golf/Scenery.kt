package golf

import kotlin.math.*
import kotlin.random.Random

/** The scene is deterministic. Only physical objects are drawn as trees and buildings. */
class Scenery internal constructor(hole:Hole) {
    val objects:List<Obstacle>
    val buildings:List<Building>
    internal val waypoints:List<V>
    private val cell=18.0
    private val columns=ceil(2*hole.width/cell).toInt()+4
    private val rows=ceil((hole.length+2*hole.margin)/cell).toInt()+4
    private val left=-hole.width-2*cell
    private val bottom=-hole.margin-2*cell
    private val grid=arrayOfNulls<MutableList<Obstacle>>(columns*rows)
    private fun col(x:Double)=floor((x-left)/cell).toInt()
    private fun row(y:Double)=floor((y-bottom)/cell).toInt()

    init {
        val fixtures=mutableListOf<Building>()
        fun place(type:Landmark,x:Int,y:Int,w:Double,d:Double,h:Double) {
            val p=V(x.toDouble(),y.toDouble())
            fixtures+=building(hole.world(p),type,w,d,h)
        }
        when(hole.site) {
            Site.REEFS -> {
                place(Landmark.REEF,23,142,6.2,8.4,5.7)
                place(Landmark.REEF,26,279,7.6,10.0,7.6)
            }
            Site.SAIL -> {
                place(Landmark.BOATHOUSE,-9,136,9.0,7.0,13.0)
                place(Landmark.YACHT,34,189,15.0,4.7,26.0)
            }
            Site.MILL -> place(Landmark.MILL,-6,130,6.6,6.6,33.0)
            Site.RETURN -> place(Landmark.BOATHOUSE,-5,260,10.0,6.2,10.0)
            Site.BEACON -> place(Landmark.TOWER,-2,197,6.0,6.0,31.0)
            Site.SALT -> place(Landmark.SALT_HOUSE,27,287,9.0,5.5,9.0)
            Site.LOCK -> {
                place(Landmark.GATE,-16,212,5.3,6.0,12.5)
                place(Landmark.GATE,16,212,5.3,6.0,12.5)
            }
            Site.CLUB -> place(Landmark.CLUBHOUSE,-3,421,23.0,9.5,16.0)
            else -> Unit
        }
        buildings=fixtures
        waypoints=fixtures.flatMap { b ->
            listOf(-1,1).flatMap { i -> listOf(-1,1).map { j ->
                V(b.origin.x+i*(b.halfX+1),b.origin.y+j*(b.halfY+1))
            } }
        }.filterNot { hole.lie(it).penalty }

        val trees=mutableListOf<Tree>()
        val rng=Random(9081+hole.site.ordinal)
        fun tree(x:Double,y:Double,r:Double,species:Species,guard:Boolean=false) {
            val p=V(x,y)
            val lie=hole.lie(p)
            if(lie!=Lie.ROUGH && !(guard && lie==Lie.FAIRWAY)) return
            if(hole.green.bankDistance(x,y)<r+3 || abs(x)+r>hole.width ||
                hole.lakes.any { it.bankDistance(x,y)<r*.65 } ||
                hole.traps.any { it.bankDistance(x,y)<r*.6 }) return
            if(hole.island?.let { abs(y-it.landing.y)<r+3 && x in it.approach.x-4..it.landing.x }==true) return
            if(fixtures.any { abs(it.origin.x-x)<it.halfX+r+3 && abs(it.origin.y-y)<it.halfY+r+3 }) return
            if(trees.any { abs(x-it.origin.x)<r+it.radius && hypot(x-it.origin.x,y-it.origin.y)<(r+it.radius)*.75 }) return
            val ratio=when(species) {
                Species.PINE -> 4.5
                Species.CYPRESS -> 5.2
                Species.ORANGE -> 2.15
                Species.BROADLEAF -> 2.8
            }
            trees+=Tree(hole.world(p),species,r,r*ratio*rng.nextDouble(.89,1.14))
        }
        // Individual shot-shaping specimens and the two rows of the orchard.
        when(hole.site) {
            Site.PINES -> {
                for(i in 0..9) {
                    tree(-5.0+sin(i*.61)*5,140.0+i*10,4.8,Species.PINE,true)
                    tree(53.0-i,149.0+i*11,4.0,Species.PINE,true)
                }
            }
            Site.GROVE -> for(i in 0..5) for(j in 0..10)
                tree(3.0+i*7+(j-6)*.8,109.0+j*10,3.1,Species.ORANGE,true)
            Site.SPIT -> {
                tree(18.0,255.0,5.1,Species.BROADLEAF,true)
                tree(24.0,248.0,4.7,Species.BROADLEAF,true)
            }
            Site.CURRENT -> for(i in 0..5)
                tree(-5.0+i*7,264.0+i*6,3.9,Species.CYPRESS,true)
            Site.MIRROR -> tree(16.0,92.0,4.0,Species.BROADLEAF,true)
            Site.RETURN -> tree(28.0,145.0,4.8,Species.CYPRESS,true)
            Site.CLUB -> for(i in 0..3) {
                tree(-30.0,383.0+i*9,3.3,Species.CYPRESS)
                tree(31.0,383.0+i*9,3.3,Species.CYPRESS)
            }
            else -> Unit
        }
        val species=when(hole.site) {
            Site.PINES,Site.CLIFF,Site.BEACON -> Species.PINE
            Site.GROVE -> Species.ORANGE
            Site.CURRENT,Site.CLUB,Site.RETURN -> Species.CYPRESS
            else -> Species.BROADLEAF
        }
        val density=when(hole.site) {
            Site.PINES -> 2.7
            Site.SALT,Site.LOCK,Site.SPIT,Site.CLIFF -> .55
            Site.SHELL,Site.ISLE -> .88
            else -> 1.38
        }
        val k=min(1.0,hole.width/65)
        repeat((hole.length*density).toInt()) {
            val y=rng.nextDouble(-hole.margin,hole.length+hole.margin)
            val edge=hole.fairway(y)
            val x=edge.center+(if(rng.nextBoolean()) 1 else -1)*(edge.half+rng.nextDouble(3.0,90.0)*k)
            if(sin(x*.087)+cos(y*.068)<-.53) return@repeat
            tree(x,y,rng.nextDouble(2.3,4.8)*k,species)
        }
        objects=fixtures+trees
        // Expanded bins cover a complete 120 Hz step of the fastest club.
        for(obj in objects) {
            val pad=obj.span+1.5
            for(i in col(obj.origin.x-pad)..col(obj.origin.x+pad))
                for(j in row(obj.origin.y-pad)..row(obj.origin.y+pad)) {
                    val n=i+j*columns
                    val bin=grid[n] ?: mutableListOf<Obstacle>().also { grid[n]=it }
                    bin+=obj
                }
        }
    }

    internal fun walkable(a:V,b:V)=buildings.none { it.blocksWalk(a,b) }

    internal fun firstHit(a:V,b:V):Hit? {
        val x=col(a.x)
        val y=row(a.y)
        if(x !in 0 until columns || y !in 0 until rows) return null
        val bin=grid[x+y*columns] ?: return null
        var first:Hit?=null
        for(i in bin.indices) {
            val obj=bin[i]
            if(abs(obj.origin.x-a.x)>obj.span+1.5 || abs(obj.origin.y-a.y)>obj.span+1.5) continue
            val hit=obj.sweep(a,b) ?: continue
            if(first==null || hit.fraction<first.fraction) first=hit
        }
        return first
    }
}
