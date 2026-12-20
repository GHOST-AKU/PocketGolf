package golf

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SensorTest {
    private class Trial(left: Boolean = false, calibration: Calibration? = null, putt: Boolean = false) {
        val detector = SwingDetector(calibration, putt, left)
        var ns = 10000000L
        var angle = 0.0
        var meter = Meter()
        val hand = if (left) -1 else 1
        fun rotate(n: Int, omega: Double) {
            repeat(n) {
                ns += 10000000L
                angle += omega * 0.01
                meter = detector.feed(Sample(ns, Q(cos(angle/2), V(y = sin(angle/2))), V(y = omega), 0.2))
            }
        }
        fun arm() {
            rotate(140,0.0)
            assertEquals(Phase.AIM,meter.phase)
            rotate(10, 0.7 * hand)
            rotate(80, 0.0)
            assertEquals(Phase.ARMED,meter.phase)
        }
    }
    @Test fun mirrorAndLatch() {
        for (left in listOf(false,true)) with(Trial(left)) {
            arm()
            rotate(35, 0.7 * hand)
            rotate(40, -0.8 * hand)
            rotate(30, 0.0)
            assertEquals(Phase.VALID,meter.phase)
            val first = meter
            rotate(50,2.0)
            assertSame(first,meter)
            assertEquals(1.0,meter.result!!.power,0.001)
        }
    }
    @Test fun gapAndImpulseRejected() {
        with(Trial()) { arm(); ns += 100000000; rotate(1,0.0); assertEquals(Phase.REJECTED,meter.phase) }
        with(Trial()) { arm(); rotate(1,6.0); assertEquals(Phase.REJECTED,meter.phase) }
    }
    @Test fun idleNeverScores() {
        with(Trial()) { rotate(800,0.5); assertNull(meter.result); assertEquals(Phase.STILL,meter.phase) }
        with(Trial()) { arm(); rotate(810,0.0); assertEquals(Phase.REJECTED,meter.phase) }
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

    @Test fun slowPuttUsesPersonalRange() {
        val d = Calibration(V(y=1.0),0.8,0.26,false)
        val m = profile(listOf(d,d.copy(speed=2.0),d.copy(span=0.27)))
        assertEquals(d,m)
        with (Trial(calibration=m,putt=true)) {
            arm()
            rotate(50,0.25)
            rotate(60,-0.25)
            rotate(25,0.0)
            assertEquals(Phase.VALID,meter.phase)
            assertTrue(meter.result!!.power in 0.73..0.85)
        }
    }

    @Test fun reversingTheWrongWayCannotScore() {
        with (Trial(calibration=Calibration(V(y=1.0),0.8,0.26,false))) {
            arm()
            rotate(30,-0.5)
            assertEquals(Phase.REJECTED,meter.phase)
        }
    }
}
