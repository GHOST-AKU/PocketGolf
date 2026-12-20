package golf

import org.junit.Assert.*
import org.junit.Test

class GameTest {
    private fun hit(r: Round, p: Double, a: Double = 0.0) =
        SimulationCore.shoot(r, SwingResult(true, 1.0, p), a, true)
    @Test fun teachingHole() {
        val first = Round(1)
        val shot = hit(first,1.0)
        assertEquals(shot,hit(first,1.2))
        assertTrue(shot.path.all { it.z >= 0 })
        val walk = first.settle(shot,100)
        assertEquals(Stage.WALK,walk.stage)
        assertTrue("landed at ${walk.y}",walk.leg().remaining in 30..45)
        assertTrue(walk.putt())
        val arrived = walk.applyStep(Reading("phone",1,100,1000)).applyStep(Reading("phone",1,200,1100))
        assertEquals(Stage.ARRIVED,arrived.stage)
        val green = arrived.copy(stage=Stage.PLAY)
        assertEquals(green,green.settle(shot,200))
        val finish = green.settle(hit(green,SimulationCore.guide(green,Club.PUTTER)),300)
        assertEquals(Stage.WON,finish.stage)
        assertEquals(2,finish.shots)
        assertEquals(finish,finish.applyStep(Reading("phone",1,300,1400)))
    }
    @Test fun directionAndSpeedMatter() {
        val r = Round(4, y = 24.0)
        assertFalse(hit(r,0.3).inCup)
        assertFalse(hit(r,1.0).inCup)
        assertFalse(hit(r,SimulationCore.guide(r,Club.PUTTER),0.2).inCup)
        assertTrue(hit(r,SimulationCore.guide(r,Club.PUTTER)).inCup)
        assertEquals(r, r.settle(hit(Round(5),1.0),500))
    }
}
