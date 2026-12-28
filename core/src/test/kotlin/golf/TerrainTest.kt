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
            assertTrue(h.name,h.scenery.objects.isNotEmpty())
            for(fixture in h.scenery.buildings) {
                if(fixture.type==Landmark.YACHT) assertEquals(Lie.WATER,h.lie(fixture.origin))
                else assertFalse(h.name,h.lie(fixture.origin).penalty)
            }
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
    @Test fun guideLinesArePlayableAndHaveDryWalkingRoutes() {
        for((i,h) in Bay.holes.withIndex()) {
            val club=Round(1,holeIndex=i).defaultClub()
            val s=tee(h,club,h.site.openingDegrees.toDouble(),club.reference)
            assertTrue(h.name,s.impacts.isEmpty())
            assertTrue(h.name,s.lie==Lie.GREEN || s.lie==Lie.FAIRWAY)
            assertTrue(h.name,s.path.all { it.z.isFinite() && it.z>=0 })
            assertEquals(0.0,s.path.last().z,0.0)
            val route=h.route(V(),s.path.last())
            for((a,b) in route.zipWithNext()) {
                assertTrue(h.name,h.scenery.walkable(a,b))
                for(j in 0..100) assertFalse(h.name,h.lie(a+(b-a)*(j*.01)).penalty)
            }
        }
    }

    @Test fun shotsStrikeActualMapLandmarks() {
        fun hit(index:Int,aim:Double,kind:ImpactKind) {
            val h=Bay.holes[index-1]
            val s=tee(h,Club.DRIVER,aim)
            val impact=s.impacts.first()
            assertEquals(h.name,kind,impact.kind)
            assertTrue(h.name,impact.outgoingSpeed in 0.0..impact.incomingSpeed*.86)
            assertTrue(impact.index in 1 until s.path.lastIndex)
            assertEquals(0.0,s.path.last().z,0.0)
        }
        hit(8,0.0,ImpactKind.SAIL)
        hit(10,0.0,ImpactKind.WALL)
        hit(14,7.0,ImpactKind.LEAVES)
        val r=Round(1,holeIndex=2,x=23.0,y=132.0)
        val reef=SimulationCore.shoot(r,SwingResult(true,power=1.0),
            atan2(r.x,r.hole().length-r.y),true,Club.CHIP)
        assertEquals(ImpactKind.ROCK,reef.impacts.first().kind)
        val yacht=Bay.holes[4].scenery.buildings.single { it.type==Landmark.YACHT }
        val from=yacht.origin+V(-3.0,-15.0,13.0)
        assertEquals(ImpactKind.CANVAS,yacht.sweep(from,from+V(y=30.0))?.kind)
    }

    @Test fun landingAgainstAWallCannotRouteWalkersThroughIt() {
        val h=Bay.holes[17]
        val b=h.scenery.buildings.single()
        val at=V(b.origin.x,b.origin.y-b.halfY-BALL_RADIUS)
        val far=at+V(y=2*b.halfY+8)
        assertTrue(b.blocksWalk(at,far))
        assertFalse(b.blocksWalk(at,h.cup))
        val route=h.route(at,far)
        assertTrue(route.size>2)
        assertTrue(route.zipWithNext().none { (p,q) -> b.blocksWalk(p,q) })
    }

    @Test fun onlyTheCentreCrossingScoresEvenBetweenSamples() {
        val v=V(y=6.0)
        // Both endpoints outside, but the 5 cm step crosses a narrow chord.
        for(side in listOf(-1,1)) {
            val gap=V(side*.053,.025)
            assertTrue(gap.length()>CUP_RADIUS)
            assertEquals(CupResult.RIM,Cup.result(gap,v,.05))
            assertEquals(CupResult.LIP_OUT,Cup.result(V(side*.055,.025),v,.05))
        }
        assertEquals(CupResult.NONE,Cup.result(V(y=.105),v,.05))
        assertEquals(CupResult.DIRECT,Cup.result(V(y=.103),v,.05))
    }

    @Test fun nearCupAssistanceStillWelcomesALightOrOffCentrePutt() {
        fun putt(speed:Double,aim:Double=0.0)=SimulationCore.shoot(Round(1,y=28.0),
            SwingResult(true,power=speed/Club.PUTTER.speed),aim,true,Club.PUTTER)
        val short=putt(2.23)
        val soft=putt(2.28)
        val offCentre=putt(2.45,.031)
        val hard=putt(3.75)
        assertFalse(short.inCup)
        assertTrue(short.path.last().y<29.92)
        assertTrue(soft.inCup)
        for(s in listOf(soft,offCentre)) {
            assertTrue(s.cupIndex>0)
            assertEquals(CUP_RADIUS,(s.path[s.cupIndex]-V(y=30.0)).length(),1e-8)
        }
        assertEquals(CupResult.RIM,offCentre.cupResult)
        assertTrue(hard.inCup)
        assertEquals(CupResult.DIRECT,hard.cupResult)
        for(s in listOf(short,offCentre,hard)) assertTrue(s.path.all { it.z==0.0 })
    }
}
