package golf

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class TerrainTest {
    private fun tee(hole:Hole,club:Club,aim:Double=0.0,power:Double=1.0) =
        SimulationCore.shoot(Round(1,holeIndex=Bay.holes.indexOf(hole)),SwingResult(true,power=power),
            Math.toRadians(aim),true,club)

    @Test fun authoredHolesHavePlayableFeatures() {
        assertEquals(18,Bay.holes.map { it.site }.distinct().size)
        assertEquals(72,Bay.par)
        assertEquals(6205,Bay.length)
        val profiles=mutableSetOf<List<Int>>()
        for(h in Bay.holes) {
            assertEquals(h.name,Lie.TEE,h.lie(V()))
            assertEquals(h.name,Lie.GREEN,h.lie(h.cup))
            val heights=(0..80).map {
                val y=h.length*it/80
                h.height(h.fairway(y).center,y)
            }
            assertTrue(heights.all { it.isFinite() })
            assertTrue(profiles.add(heights.map { (it*10).roundToInt() }))
            val s=tee(h,if(h.par==3) Club.recommend(Round(1,holeIndex=Bay.holes.indexOf(h))) else Club.DRIVER)
            val buildings=h.scenery.buildings.joinToString { it.label+" "+h.lie(it.origin) }
            println("%s  %.1f..%.1f  trees=%d  tee=%.1f  %s  %s  %s".format(
                h.name, heights.min(), heights.max(),h.scenery.objects.size,
                s.distance(),s.lie,s.impacts.map { it.kind },buildings))
            assertTrue(h.name,h.scenery.objects.isNotEmpty())
            assertTrue(h.name,h.scenery.buildings.none { h.lie(it.origin).penalty })
            assertTrue(h.site.difficulty in 1..5)
        }
    }

    @Test fun islandIsSurroundedByWaterButHasADryRoute() {
        val h=Bay.holes.single { it.site==Site.ISLE }
        val bridge=h.island!!
        for(i in 0 until 72) {
            val a=i*PI/36
            val p=h.cup+V(cos(a),sin(a))*32.0
            if(bridge.onDeck(p.x,p.y)) continue
            assertEquals(Lie.WATER,h.lie(p))
            assertEquals(h.height(h.cup+V(y=32.0)),h.height(p),1e-7)
        }
        val route=h.route(V(),h.cup)
        assertTrue(route.contains(bridge.approach) && route.contains(bridge.landing))
        assertEquals(route.asReversed(),h.route(h.cup,V()))
        for((a,b) in route.zipWithNext()) for(i in 0..100) {
            val p=a+(b-a)*(i*.01)
            assertFalse("Water at $p",h.lie(p).penalty)
        }
        assertTrue((-8..0).any { tee(h,Club.IRON7,it.toDouble()).lie==Lie.GREEN })
    }

    @Test fun sameLaunchReactsToRelief() {
        val uphill=Bay.holes.single { it.site==Site.PINES }
        val downhill=Bay.holes.single { it.site==Site.RETURN }
        fun play(h:Hole)=SimulationCore.simulate(h.copy(wind=V()),Round(1),SwingResult(true,power=1.0),
            Math.toRadians(7.0),true,Club.IRON7)
        val climb=play(uphill)
        val drop=play(downhill)
        assertEquals(climb.launch,drop.launch)
        assertTrue(climb.carry<drop.carry)
        for(h in Bay.holes) {
            val p=h.cup+V(1.0,-2.0)
            val n=h.normalAt(p)
            assertEquals(1.0,n.length(),1e-10)
            val slope=h.slopeAt(p)
            assertTrue(h.name,slope.length()<.06)
            assertTrue(h.height(p+slope*.1)<=h.height(p)+1e-6)
        }
    }

    @Test fun solidAndPorousObjectsAreDifferent() {
        val h=Bay.holes.single { it.site==Site.PINES }
        val tree=h.scenery.objects.filterIsInstance<Tree>().first()
        fun pass(p:V)=tree.sweep(p-V(y=8.0),p+V(y=8.0))
        assertEquals(ImpactKind.LEAVES,pass(tree.crown)?.kind)
        assertEquals(ImpactKind.TRUNK,pass(tree.origin+V(z=.45))?.kind)
        assertNull(pass(tree.origin+V(z=tree.height+1)))
        assertNull(tree.sweep(tree.crown,tree.crown+V(x=.1)))
        val b=Bay.holes.single { it.site==Site.BEACON }.scenery.buildings.single()
        val mid=b.origin+V(z=3.0)
        assertEquals(ImpactKind.WALL,b.sweep(mid-V(y=12.0),mid+V(y=12.0))?.kind)
        assertNull(b.sweep(mid+V(-12.0,0.0,b.height),mid+V(12.0,0.0,b.height)))
    }
}
