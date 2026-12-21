package golf

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class FreeGripTest {
    // Same physical motion with the device mounted at arbitrary angles.
    private class Trial(val mount:Q=Q(),continuous:Boolean=false) {
        val detector=SwingDetector(false,false,continuous)
        var t=0L
        var pose=Q()
        var m=Meter()
        val hits=mutableListOf<Contact>()
        val inverse=mount.relative(Q())
        fun move(n:Int,rate:Double,plane:Double=0.0,twist:Double=0.0) {
            val omega=V(-sin(plane)*rate,twist,cos(plane)*rate)
            repeat(n) {
                pose *= Q.rotation(omega*.01)
                t+=10_000_000L
                m=detector.feed(Sample(t,pose*mount,inverse.rotate(omega),.2,
                    down=inverse.rotate(V(y=-1.0))))
                m.result?.contact?.let { if(hits.lastOrNull()!==it) hits.add(it) }
            }
        }
        init { move(100,0.0); assertEquals(Phase.ARMED,m.phase) }
    }

    @Test fun gripDoesNotChangeContact() {
        val strikes=listOf(Q(),Q.rotation(V(x=PI/2)),Q.rotation(V(z=PI/2)),Q.rotation(V(2.1,.7,.4)),
            Q.rotation(V(y=PI)),Q.rotation(V(z=PI))).map { grip ->
            val tr=Trial(grip)
            tr.move(42,1.4,.64)
            tr.move(32,-3.2,.82,.19)
            tr.hits.single()
        }
        val first=strikes.first()
        for (s in strikes) {
            assertEquals(first.rate,s.rate,1e-6)
            assertEquals(first.twist,s.twist,1e-6)
            assertEquals(first.path,s.path,1e-6)
            assertEquals(first.miss,s.miss,1e-6)
            assertEquals(first.plane,s.plane,1e-6)
        }
    }

    @Test fun loopedReturnCreatesGlancingContact() {
        val t=Trial()
        t.move(40,1.5)
        t.move(52,-2.8,.78)
        val hit=t.hits.single()
        assertTrue(hit.miss>.3)
        val launch=SimulationCore.launch(Club.IRON7,Lie.FAIRWAY,t.m.result!!,false)
        assertTrue(abs(launch.sidespin)>10)
        assertTrue(launch.speed<Club.IRON7.speed)
    }

    @Test fun multiplePumpsBeforeContact() {
        val t=Trial()
        t.move(40,1.4)
        repeat(3) { t.move(17,-1.6); t.move(17,1.6) }
        assertTrue(t.hits.isEmpty())
        t.move(45,-2.0)
        assertEquals(1,t.hits.size)
    }

    @Test fun continuousCountsBothDirectionsButRoundLatches() {
        for (repeatMode in listOf(true,false)) {
            val t=Trial(continuous=repeatMode)
            t.move(30,1.5)
            repeat(6) { t.move(45,if(it%2==0) -2.0 else 2.0) }
            assertEquals(if(repeatMode) 6 else 1,t.hits.size)
        }
    }
}
