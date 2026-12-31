package com.ghostaku.pocketgolf

import androidx.room.Room
import golf.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Optional local data-contract scenarios. Synthetic outcomes deliberately
 * isolate Room and the confirmation boundary from motion/physics accuracy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class JournalTest {
    private var serial=0L
    private var time=10_000L
    private val clock=JournalClock({ UUID(0x4000,Long.MIN_VALUE + ++serial) },{ time },{ serial*1000 })

    private fun outcome(r:Round,win:Boolean=false,valid:Boolean=true):Shot {
        val target=if(win) r.hole().cup else V(0.0,3.0)
        return Shot(r.id,r.shots+1,listOf(r.pos(),target),win,false,Launch(2.0,0.0,0.0,0.0,0.0,false),
            Club.PUTTER,r.hole().lie(target),0.0,(target-r.pos()).length(),SwingResult(valid,power=.5))
    }

    private fun local(block:suspend (RoundDao)->Unit) {
        val db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GolfDb::class.java)
            .allowMainThreadQueries().build()
        try { runBlocking { block(db.dao()) } } finally { db.close() }
    }

    @Test fun scoreReceiptsAndResume()=local { dao ->
        val a=dao.openRound(clock)
        val gate=StrokeGate(a,clock)
        assertNull(gate.confirm(outcome(a.round,valid=false),0.0))
        gate.cancel()
        assertNull(gate.confirm(outcome(a.round),0.0))
        assertEquals(1L,serial)
        val armed=StrokeGate(a,clock)
        val first=armed.confirm(outcome(a.round),0.0)!!
        assertNull(armed.confirm(outcome(a.round),0.0))
        // Failure after the score insert, while allocating the walk, rolls the transaction back.
        val interrupted=JournalClock({ error("interrupted") },{ time },{ 0L })
        assertTrue(runCatching { dao.record(first,interrupted) }.isFailure)
        assertEquals(a,dao.read())
        assertNull(dao.shot(first.id))
        val b=dao.record(first,clock)
        assertEquals(b,dao.record(first,clock))
        assertTrue(runCatching { dao.record(first.copy(aim=.3),clock) }.exceptionOrNull() is ShotConflict)
        assertEquals(b,dao.openRound(clock))
        assertEquals(1,b.round.shots)
        val leg=dao.walk(b.roundId,b.round.id,b.round.shots)!!
        assertEquals(first.id,leg.shotId)
        assertFalse(dao.spend(b.round.id,1,false,clock))
        assertTrue(dao.spend(b.round.id,1,true,clock))
        assertFalse(dao.spend(b.round.id,1,true,clock))
        assertEquals(0,dao.walk(b.roundId,b.round.id,1)!!.debit)
        dao.advance(b.round.id,1,clock)
        time=100 // wall clock went backwards
        var save=dao.openRound(clock)
        for(index in Bay.holes.indices) {
            assertEquals(a.roundId,save.roundId)
            assertEquals(index,save.round.holeIndex)
            val event=StrokeGate(save,clock).confirm(outcome(save.round,win=true),0.0)!!
            assertNotEquals(first.id,event.id)
            val won=dao.record(event,clock)
            assertEquals(index+2,dao.shot(event.id)!!.sequence)
            val route=won.round.teeWalk()
            dao.advance(won.round.id,won.round.shots,clock)
            if(index<Bay.holes.lastIndex) {
                assertEquals(won,dao.read())
                val price=requireNotNull(route).steps
                val next=dao.transfer(won.round.id,won.round.shots,price,true,clock)!!
                assertTrue(next.round.previousAid)
                assertEquals(0,dao.walk(next.roundId,next.round.id,0)!!.debit)
            } else assertNull(route)
            save=dao.openRound(clock)
        }
        assertEquals("COMPLETED",dao.journal(a.roundId)!!.status)
        assertNotEquals(a.roundId,save.roundId)
        assertEquals(save,dao.record(first,clock))
        val next=dao.restart(save,clock)!!
        assertNotEquals(save.roundId,next.roundId)
        assertEquals("ABANDONED",dao.journal(save.roundId)!!.status)
    }

    @Test fun transferChargesOnceAndKeepsTheHoleScore()=local { dao ->
        val a=dao.openRound(clock)
        val event=StrokeGate(a,clock).confirm(outcome(a.round,win=true),0.0)!!
        val won=dao.record(event,clock).round
        val cost=won.teeWalk()!!.steps
        assertTrue(cost>0)
        assertNull(dao.transfer(won.id,won.shots,cost,false,clock))
        assertEquals(won,dao.openRound(clock).round)
        dao.syncSteps(1,10,20,10000)
        assertNull(dao.transfer(won.id,won.shots,cost-1,false,clock))
        val next=dao.transfer(won.id,won.shots,cost,false,clock)!!
        assertEquals(1,next.round.holeIndex)
        assertEquals(0,next.round.steps)
        assertEquals(won.steps+cost,next.round.previousSteps)
        assertEquals(won.scores(),next.round.scores().dropLast(1))
        assertEquals(cost,dao.walk(a.roundId,next.round.id,0)!!.debit)
        assertNull(dao.transfer(won.id,won.shots,cost,false,clock))
        assertEquals(10000L-cost,dao.wallet()!!.available)
        assertEquals(next,dao.openRound(clock))
    }

    @Test fun debitAndLateCallbacks()=local { dao ->
        val start=dao.openRound(clock)
        val first=StrokeGate(start,clock).confirm(outcome(start.round),0.0)!!
        val b=dao.record(first,clock)
        dao.syncSteps(1,10,20,10000)
        val old=dao.wallet()!!
        val price=b.round.leg().remaining
        assertTrue(dao.spend(b.round.id,1,false,clock))
        assertFalse(dao.spend(b.round.id,1,false,clock))
        assertEquals(10000L-price,dao.wallet()!!.available)
        assertEquals(price,dao.walk(start.roundId,b.round.id,1)!!.debit)
        dao.selectSteps("phone")
        dao.selectSteps("hc")
        assertFalse(dao.importSteps(old.revision,StepWindow(1,10,50,10),StepSnapshot("hc",15000)))
        assertEquals(10000L-price,dao.wallet()!!.available)
    }

    @Test fun oneBalanceAcrossDaysAndBoots() {
        fun day(n:Long,t:Long)=StepWindow(n,100*n,100*n+t,100*n)
        val ten=StepLedger().observe(day(1,1),StepSnapshot("hc",10000))!!
        val spent=ten.copy(used=1200)
        val same=spent.observe(day(1,2),StepSnapshot("hc",10000))!!
        assertEquals(8800L,same.available)
        val more=same.observe(day(1,3),StepSnapshot("hc",12000))!!
        assertEquals(10800L,more.available)
        val tomorrow=more.observe(day(2,1),StepSnapshot("hc",2000))!!
        assertEquals(12800L,tomorrow.available)
        fun StepLedger.phone(t:Long,n:Long,boot:Int)=
            observe(day(2,t),StepSnapshot("phone",n,StepKind.COUNTER,boot))!!
        val first=tomorrow.phone(2,90_000,1)
        val next=first.phone(3,90_010,1).phone(4,90_010,1).phone(5,3,2)
        assertEquals(12810L,next.available)
        val back=next.observe(day(2,6),StepSnapshot("hc",2010))!!
        assertEquals(12810L,back.available)
        assertNull(back.observe(day(2,6),StepSnapshot("hc",2010)))
    }
}
