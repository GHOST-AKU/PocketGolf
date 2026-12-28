package golf

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PhysicsTest {
    private val contact=Contact(2.4,.44,.15,-.03,.01,.02,.016,160.0)
    private val motion=SwingResult(true,contact=contact)
    @Test fun sameClubSameInputNearAndFar() {
        val far=Round(1,y=5.0)
        val near=far.copy(y=18.0)
        assertEquals(Lie.FAIRWAY,far.lie())
        assertEquals(far.lie(),near.lie())
        for (club in Club.entries) for (touch in listOf(false,true)) {
            val swing=if(touch) SwingResult(true,power=club.reference) else motion
            val a=SimulationCore.shoot(far,swing,0.0,touch,club)
            val b=SimulationCore.shoot(near,swing,0.0,touch,club)
            assertEquals(a.launch,b.launch)
            assertEquals(a.carry,b.carry,.00001)
        }
    }
    @Test fun sameLaunchCanStopShortOrCrossTheCup() {
        val putt=motion.copy(contact=contact.copy(rate=.6,path=0.0,miss=0.0,twist=0.0))
        fun hit(y:Double) = SimulationCore.shoot(Round(2,y=y),putt,0.0,false,Club.PUTTER)
        val far=hit(22.0)
        val near=hit(28.0)
        assertEquals(far.launch,near.launch)
        assertTrue(far.path.last().y<30)
        assertFalse(far.inCup)
        assertTrue(near.inCup)
        assertEquals(V(y=30.0),near.path.last())
    }
    @Test fun reportCappedImpactWithoutCancellingTheShot() {
        for (club in Club.entries) {
            fun launch(rate:Double) = SimulationCore.launch(club,Lie.FAIRWAY,
                motion.copy(contact=contact.copy(rate=rate,path=0.0,twist=0.0,miss=0.0)),false)
            assertFalse(launch(.6).limited)
            assertTrue(launch(.6).speed < launch(1.0).speed)
            assertTrue(launch(7.0).limited)
            assertEquals(club.speed,launch(7.0).speed,1e-8)
        }
    }

    @Test fun spinAxisAltersFlight() {
        fun hit(sign:Double) = SimulationCore.shoot(Round(2,y=5.0),
            motion.copy(contact=contact.copy(twist=.16*sign,path=0.0)),0.0,false,Club.CHIP)
        val a=hit(-1.0)
        val b=hit(1.0)
        assertTrue(a.launch.backspin>0)
        assertTrue(a.launch.sidespin*b.launch.sidespin<0)
        assertEquals(a.carry,b.carry,1e-6)
        assertTrue(a.path.last().x*b.path.last().x<0)
        assertTrue(a.roll>0)
    }
}
