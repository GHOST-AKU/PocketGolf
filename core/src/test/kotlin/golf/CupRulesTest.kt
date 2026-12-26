package golf

import org.junit.Assert.*
import org.junit.Test

class CupRulesTest {
    private fun putt(speed:Double, aim:Double=0.0, assist:Boolean=true)=
        SimulationCore.shoot(Round(1,y=28.0),SwingResult(true,power=speed/Club.PUTTER.speed),
            aim,true,Club.PUTTER,assist)

    @Test fun sameSwingUntilCapture() {
        for ((speed,angle) in listOf(3.1 to 0.0,2.5 to .04)) {
            val saved=putt(speed,angle)
            val natural=putt(speed,angle,false)
            assertEquals(CupResult.ASSISTED,saved.cupResult)
            assertTrue(saved.inCup)
            assertFalse(natural.inCup)
            assertEquals(natural.launch,saved.launch)
            val n=saved.cupIndex+1
            assertEquals(natural.path.take(n),saved.path.take(n))
            assertTrue(saved.path.all { it.z==0.0 })
            assertEquals(V(y=30.0),saved.path.last())
        }
    }

    @Test fun skillAndOverrunsRemainVisible() {
        assertEquals(CupResult.DIRECT,putt(2.55).cupResult)
        assertEquals(putt(2.55,assist=false),putt(2.55))
        assertTrue(putt(3.75).path.last().y>30)
        assertFalse(putt(2.5,.10).inCup)
        assertFalse(putt(2.0).inCup)
    }

    @Test fun glancingHitsHaveLessTimeToDrop() {
        fun cross(x:Double,v:Double)=Cup.result(V(x,.005),V(y=v),v/120,false)
        assertEquals(CupResult.DIRECT,cross(0.0,1.4))
        assertEquals(CupResult.RIM,cross(.045,.8))
        assertEquals(CupResult.LIP_OUT,cross(.045,1.4))
        assertEquals(CupResult.NONE,Cup.result(V(y=-.06),V(y=.01),.0001,true))
    }

    @Test fun slopeMatchesSurfaceForEveryHole() {
        for (hole in Bay.holes) {
            val d=V(2.1,-3.4)
            fun height(p:V)=hole.contour.height(p)-(p dot hole.downhill)
            val slope=hole.slopeAt(hole.cup+d)
            for(axis in listOf(V(x=1.0),V(y=1.0))) {
                val step=axis*.0001
                assertEquals((height(d-step)-height(d+step))/.0002,slope dot axis,1e-8)
            }
        }
    }
}
