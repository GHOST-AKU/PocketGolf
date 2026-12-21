package golf

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class TempoTest {
    // The virtual grip traces the same arc at different tempos. A short smooth
    // acceleration pulse peaks near impact. The last samples are the finish.
    private fun replay(hz:Int, backMs:Int, downMs:Int, arc:Double, acceleration:Double,
                       left:Boolean=false, putt:Boolean=false, plane:Double=.5):Meter {
        val detector=SwingDetector(putt,left)
        val axis=V(-sin(plane),0.0,cos(plane)*if (left) -1 else 1)
        var last=0.0
        var m=Meter()
        for (i in 1..hz*4) {
            val t=1000.0*i/hz-1000
            val x=(t-backMs)/downMs
            val angle=when {
                t<0 -> 0.0
                t<backMs -> arc*(.5-.5*cos(PI*t/backMs))
                x<=2 -> arc*cos(PI*.5*x)
                else -> -arc
            }
            val accel=.2+acceleration*exp(-((x-1)/.48).pow(2))
            m=detector.feed(Sample((i*1e9/hz).roundToLong(),Q.rotation(axis*angle),axis*((angle-last)*hz),accel))
            if (m.result!=null) break
            last=angle
        }
        return m
    }
    @Test fun quickReturn() {
        val m=replay(100,340,135,.82,7.0)
        assertEquals(m.toString(),Phase.VALID,m.phase)
    }
    @Test fun briskHandAcceleration() {
        val m=replay(100,300,155,.45,25.0)
        assertEquals(m.toString(),Phase.VALID,m.phase)
    }
    @Test fun fastAtDifferentSampleRates() {
        val failures=mutableListOf<String>()
        for (hz in listOf(25,30,50,100,200)) for (left in listOf(false,true))
            for (plane in listOf(.2,.7,1.1)) for (down in listOf(65,95,130,185,250)) {
                val m=replay(hz,down*2,down,.52,23.0,left,false,plane)
                if (m.phase!=Phase.VALID) failures.add("$hz Hz $down ms ${m.result?.errorReason}")
            }
        assertTrue("${failures.size} of 150 failures, ${failures.take(3)}",failures.isEmpty())
    }
    @Test fun fastPutts() {
        for (hz in listOf(30,50,100,200)) {
            val m=replay(hz,155,82,.14,3.0,putt=true)
            assertEquals(m.toString(),Phase.VALID,m.phase)
        }
    }
}
