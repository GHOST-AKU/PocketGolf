package golf

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SensorTest {
    private class Trial(left: Boolean = false, putt: Boolean = false, plane: Double = 0.5,
                        val step: Long = 10_000_000L) {
        val detector = SwingDetector(putt,left)
        var ns = 10000000L
        var q = Q()
        var meter = Meter()
        private val axis = V(-sin(plane),0.0,cos(plane)*if (left) -1 else 1)
        fun rotate(n: Int, speed: Double, twist: Double = 0.0, off: Double = 0.0) {
            repeat(n) {
                ns += step
                val gyro = axis*speed + V(y=twist) + V(axis.z,0.0,-axis.x)*off
                q *= Q.rotation(gyro * (step/1e9))
                meter = detector.feed(Sample(ns,q,gyro,0.2))
            }
        }
        fun arm() {
            rotate((1_000_000_000L/step).toInt(),0.0)
            assertEquals(Phase.ARMED,meter.phase)
        }
        fun swing(rate: Double, twist: Double=0.0, off: Double=0.0): SwingResult {
            arm()
            rotate((400_000_000L/step).toInt(),0.80)
            rotate((460_000_000L/step).toInt(),-rate,twist,off)
            rotate(30,0.0)
            assertEquals(meter.toString(),Phase.VALID,meter.phase)
            return meter.result!!
        }
    }
    @Test fun mirrorAndLatch() {
        for (left in listOf(false,true)) for (dt in listOf(10_000_000L,20_000_000L,33_333_333L)) {
            with(Trial(left,step=dt)) {
                val result = swing(1.25)
                val first = meter
                rotate(50,2.0)
                assertSame(first,meter)
                assertEquals(1.25,result.contact!!.rate,0.01)
            }
        }
    }
    @Test fun gapAndImpulseRejected() {
        with(Trial()) { arm(); ns += 100000000; rotate(1,0.0); assertEquals(Phase.REJECTED,meter.phase) }
        with(Trial()) {
            arm()
            rotate(1,6.0)
            rotate(1,-6.0)
            rotate(40,0.0)
            assertNull(meter.result)
        }
        with(Trial()) {
            arm()
            assertEquals(Phase.REJECTED,detector.feed(Sample(ns+step,q,V(),90.0)).phase)
        }
        with(Trial()) {
            arm()
            assertEquals(Phase.REJECTED,detector.feed(Sample(ns+step,q,V(),0.0,true)).phase)
        }
    }
    @Test fun idleNeverScores() {
        with(Trial()) { rotate(800,0.5); assertNull(meter.result); assertEquals(Phase.STILL,meter.phase) }
        with(Trial()) { arm(); rotate(1260,0.0); assertEquals(Phase.REJECTED,meter.phase) }
    }
    @Test fun yawAloneDoesNotSwingTheShaft() {
        with(Trial()) {
            arm()
            rotate(50,0.0,1.0)
            rotate(60,0.0,-1.0)
            assertEquals(Phase.ARMED,meter.phase)
        }
    }
    @Test fun shortWaggleDoesNotCancelNextSwing() {
        with(Trial()) {
            arm()
            rotate(12,0.5)
            rotate(12,-0.5)
            rotate(20,0.0)
            assertEquals(Phase.ARMED,meter.phase)
            rotate(40,0.9)
            rotate(46,-1.1)
            assertEquals(Phase.VALID,meter.phase)
        }
    }
    @Test fun stoppingBeforeImpactDoesNotScore() {
        with(Trial()) {
            arm()
            rotate(50,0.8)
            rotate(20,-0.9)
            rotate(400,0.0)
            assertEquals(Phase.REJECTED,meter.phase)
        }
    }
    @Test fun smallPendulumPutt() {
        with(Trial(putt=true)) {
            arm()
            rotate(40,0.3)
            rotate(40,-0.6)
            assertEquals(Phase.VALID,meter.phase)
            val green = Round(1,y=24.9)
            val putt = SimulationCore.shoot(green,meter.result!!,0.0,false,Club.PUTTER)
            assertTrue(putt.inCup)
            assertTrue(putt.path.all { it.z == 0.0 })
        }
    }

    private fun hit(rate: Double, plane: Double=0.5, twist: Double=0.0, off: Double=0.0, from: Double=0.0) =
        SimulationCore.shoot(Round(1,y=from),Trial(plane=plane).swing(rate,twist,off),0.0,false,Club.CHIP)

    @Test fun actualImpactControlsFlightAndRoll() {
        val normal = hit(3.2)
        assertTrue(normal.path.last().y in 23.0..27.0)
        assertEquals(normal,hit(3.2))
        assertTrue(hit(1.25).path.last().y < normal.path.last().y-5)
        assertTrue(hit(2.0).launch.speed>hit(1.5).launch.speed)
        assertEquals(normal.launch.speed,hit(4.0).launch.speed,0.01)
        assertEquals(normal.launch.speed,hit(3.2,from=9.0).launch.speed,1e-7)
        assertEquals(normal.path.last().y,hit(3.2,from=9.0).path.last().y-9.0,0.01)
    }
    @Test fun twistingAndChangingPlaneMoveTheLanding() {
        val open = hit(1.2,twist=0.36)
        val shut = hit(1.2,twist=-0.36)
        assertTrue(open.launch.sidespin * shut.launch.sidespin < 0.0)
        assertTrue(open.path.last().x * shut.path.last().x < 0.0)
        assertTrue(abs(open.path.last().x-shut.path.last().x) > .04*open.distance())
        val cut = hit(1.2,off=0.23)
        assertTrue(abs(cut.launch.sidespin)>0.02)
        assertTrue(abs(cut.launch.offset)>0.01)
    }

    @Test fun stepsResetAndCap() {
        val r = Reading("phone", 1, 100, 70)
        var w = WalkLeg(3.0).accept(r).accept(r.copy(ns=200,total=72))
        assertEquals(2,w.credited)
        assertEquals(w,w.accept(r))
        w = w.accept(r.copy(ns=300,total=0)).accept(r.copy(boot=2)).accept(r.copy(source="other", boot=2))
        assertEquals(2,w.credited)
        w = w.accept(Reading("other",2,200,1000))
        assertEquals(5,w.credited)
        assertEquals(w,w.accept(r))
    }

}
