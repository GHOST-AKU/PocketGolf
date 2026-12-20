package golf

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class CourseTest {
    private fun shot(r: Round, club: Club, aim: Double=0.0, power:Double=club.reference) =
        SimulationCore.shoot(r,SwingResult(true,1.0,power),Math.toRadians(aim),true,club)

    @Test fun compareClubsAndWind() {
        val tee = Round(10,holeIndex=1)
        val shots = Club.entries.map { shot(tee,it,-12.0,1.0) }
        for (s in shots) {
            println("${s.club} ${s.distance()} ${s.lie} ${s.path.last()}")
            assertTrue(s.path.all { it.z>=0 && it.length().isFinite() })
            assertTrue(s.launch.speed>0)
        }
        assertTrue(shots.zipWithNext().all { (a,b) -> a.distance()>b.distance() })
        assertTrue(shot(tee,Club.IRON9).path.last().x>0.0)
        assertTrue(shot(tee.copy(holeIndex=2),Club.IRON9).path.last().x<0.0)
        assertEquals(shots.first(),shot(tee,Club.DRIVER,-12.0))
        assertEquals(Lie.FAIRWAY,shots.first().lie)
    }

    @Test fun waterAndOutAreSinglePenalties() {
        val r = Round(22,holeIndex=1)
        for ((s,lie) in listOf(shot(r,Club.DRIVER) to Lie.WATER,shot(r,Club.DRIVER,-55.0) to Lie.OUT)) {
            assertEquals(lie,s.lie)
            val next = r.settle(s,200)
            assertEquals(Stage.PLAY,next.stage)
            assertEquals(2,next.shots)
            assertEquals(1,next.penalties)
            assertEquals(r.pos(),next.pos())
            assertEquals(next,next.settle(s,300))
        }
    }

    @Test fun dryPathAroundLakes() {
        for (h in Bay.holes) for (lake in h.lakes) {
            val a=V(lake.x,lake.outline.minOf { it.y }-5)
            val b=V(lake.x,lake.outline.maxOf { it.y }+5)
            val points=h.route(a,b)
            assertTrue(points.size>2)
            assertTrue(points.zipWithNext().all { (p,q) -> h.lakes.none { it.crosses(p,q) } })
            assertTrue(points.zipWithNext { p,q -> (q-p).length() }.sum()>(b-a).length())
        }
    }

    @Test fun sandAndRoughCostSpeed() {
        val r=Round(23,holeIndex=2)
        val bunker=r.copy(x=-30.0,y=192.0)
        val rough=r.copy(x=-90.0,y=185.0)
        assertEquals(Lie.SAND,bunker.lie())
        assertEquals(Club.WEDGE,Club.recommend(bunker))
        assertEquals(Lie.ROUGH,rough.lie())
        assertTrue(shot(bunker,Club.IRON9).launch.speed < shot(rough,Club.IRON9).launch.speed)
        assertTrue(shot(rough,Club.IRON9).launch.speed < shot(r,Club.IRON9).launch.speed)
        assertTrue(shot(bunker,Club.WEDGE).distance()>shot(bunker,Club.CHIP).distance())
    }
}

class RoundTest {
    @Test fun threeHoles() {
        var r=Round(1)
        repeat(3) { i ->
            assertEquals(i,r.holeIndex)
            while (r.stage!=Stage.WON && r.shots<12) {
                val (club,aim) = when {
                    i==1 && r.shots==0 -> Club.DRIVER to -12.0
                    i==2 && r.shots==0 -> Club.DRIVER to 2.0
                    i==2 && r.shots==1 -> Club.IRON7 to 15.0
                    r.putt() -> Club.PUTTER to listOf(0.0,1.6,-.6)[i]
                    i==0 -> Club.CHIP to 0.0
                    else -> Club.IRON9 to 0.0
                }
                val power=when(club) {
                    Club.IRON9 -> .90
                    Club.PUTTER -> listOf(.51,.68,.70)[i]
                    else -> 1.0
                }
                val s = SimulationCore.shoot(r,SwingResult(true,1.0,power),Math.toRadians(aim),true,club)
                println("$i ${r.shots} $club $aim ${s.lie} ${s.path.last()} ${s.distance()}")
                assertFalse(s.lie.penalty)
                r=r.settle(s,200)
                if (r.stage==Stage.WALK) {
                    r=r.applyStep(Reading("phone",1,100,0)).applyStep(Reading("phone",1,200,1000))
                    assertEquals(Stage.ARRIVED,r.stage)
                    r=r.copy(stage=Stage.PLAY)
                }
            }
            assertEquals(Stage.WON,r.stage)
            assertEquals(i+1,r.scores().size)
            assertTrue(r.steps>0)
            val total=r.steps+r.previousSteps
            r=r.next(r.id+1)
            assertEquals(if(i==2) 0 else total,r.previousSteps)
        }
        assertEquals(0,r.holeIndex)
    }
}

class BankTest {
    @Test fun fromShorelineBackToPin() {
        for (h in Bay.holes) for (lake in h.lakes) for (p in lake.outline) {
            val bank=lake.point(atan2((p.y-lake.y)/lake.ry,(p.x-lake.x)/lake.rx),1.002)
            if (h.lie(bank).penalty) continue
            val route=h.route(bank,h.cup)
            assertTrue(route.zipWithNext().all { (a,b) -> h.lakes.none { it.crosses(a,b) } })
        }
    }
}

class ReplayTest {
    @Test fun seededShotsAndWalksStayInBoundsAfterSettlement() {
        val rng=java.util.Random(67)
        var n=0
        var water=0
        var out=0
        var detours=0
        for ((index,hole) in Bay.holes.withIndex()) repeat(1000) {
            val r=Round(n.toLong(),holeIndex=index,
                x=(rng.nextDouble()-.5)*hole.width*1.9,y=rng.nextDouble()*hole.length)
            if (r.lie().penalty) return@repeat
            val club=Club.entries[rng.nextInt(Club.entries.size)]
            val result=SwingResult(true,1.0,rng.nextDouble())
            val shot=SimulationCore.shoot(r,result,(rng.nextDouble()-.5)*2.5,true,club)
            val after=r.settle(shot,200)
            assertFalse(after.lie().penalty)
            assertTrue(shot.path.all { it.z>=0 && it.length().isFinite() })
            val path=after.route()
            assertTrue(path.zipWithNext().all { (a,b) -> hole.lakes.none { it.crosses(a,b) } })
            if (path.size>2) detours++
            if (shot.lie==Lie.WATER) water++
            if (shot.lie==Lie.OUT) out++
            n++
        }
        println("$n shots, $water water, $out OB, $detours detours")
        assertTrue(n>2000 && water>0 && out>0 && detours>0)
    }
}
