package golf

import golf.Club.*
import org.junit.Assert.*
import org.junit.Test

/** Fixed player inputs only. No teleports, target seeking or test terrain.
 * Changing a green can legitimately require a different approach or putt. */
class BayWalkthroughTest {
    private data class Stroke(val club:Club,val percent:Int,val degrees:Int=0)
    private fun putt(percent:Int,degrees:Int=0)=Stroke(PUTTER,percent,degrees)

    private fun afterDrive(site:Site)=when(site) {
        Site.TIDE -> listOf(putt(52))
        Site.CRESCENT -> listOf(Stroke(IRON9,88),putt(47))
        Site.REEFS -> listOf(Stroke(IRON7,95,16),Stroke(IRON9,96),putt(54))
        Site.PINES -> listOf(Stroke(DRIVER,80),putt(46,-1))
        Site.SAIL -> listOf(Stroke(IRON7,100),putt(47))
        Site.ISLE -> listOf(putt(54,-1))
        Site.SPIT -> listOf(Stroke(DRIVER,90,-10),Stroke(IRON9,88),putt(48,-1))
        Site.MILL -> listOf(Stroke(DRIVER,86,1),putt(53,1))
        Site.RETURN -> listOf(Stroke(IRON9,85,-20),Stroke(IRON9,82),putt(50,-1))
        Site.BEACON -> listOf(Stroke(DRIVER,80),putt(58,1))
        Site.SALT -> listOf(Stroke(DRIVER,100,-6),Stroke(IRON9,96),putt(49))
        Site.SHELL -> listOf(putt(58,-1))
        Site.LOCK -> listOf(Stroke(DRIVER,84,-1),putt(52,1))
        Site.GROVE -> listOf(Stroke(DRIVER,76),putt(53,-1))
        Site.CURRENT -> listOf(Stroke(DRIVER,95,8),Stroke(IRON9,98),putt(51))
        Site.MIRROR -> listOf(Stroke(WEDGE,80),putt(49))
        Site.CLIFF -> listOf(Stroke(IRON7,100,-2),putt(53,1))
        Site.CLUB -> listOf(Stroke(DRIVER,74,-1),putt(55,1))
    }

    @Test fun completeRoundWithoutPenaltiesAndStartFresh() {
        var round=Round(1)
        val scores=mutableListOf<Int>()
        var used=0
        for((i,h) in Bay.holes.withIndex()) {
            assertEquals(i,round.holeIndex)
            assertEquals(used,round.previousSteps)
            val drive=Stroke(round.defaultClub(),100,h.site.openingDegrees)
            val line=listOf(drive)+afterDrive(h.site)
            for((j,input) in line.withIndex()) {
                val context="${h.name} ${j+1} $input"
                assertEquals(context,Stage.PLAY,round.stage)
                if(input.club==PUTTER) assertTrue(context,round.putt())
                if(h.site==Site.REEFS && input.club==PUTTER) {
                    val short=SimulationCore.shoot(round,SwingResult(true,power=.53),0.0,true,PUTTER)
                    assertFalse(short.inCup)
                }
                val s=SimulationCore.shoot(round,SwingResult(true,power=input.percent*.01),
                    Math.toRadians(input.degrees.toDouble()),true,input.club)
                assertFalse(context,s.lie.penalty)
                assertTrue(context,s.impacts.isEmpty())
                assertEquals(context,j==line.lastIndex,s.inCup)
                round=round.settle(s,100L+j)
                if(!s.inCup) {
                    assertEquals(context,Stage.WALK,round.stage)
                    val count=round.leg().remaining
                    assertTrue(context,count>0)
                    round=round.applyStep(Reading("synthetic",1,1,0))
                        .applyStep(Reading("synthetic",1,2,count.toLong()))
                    used+=count
                    assertEquals(context,Stage.ARRIVED,round.stage)
                    assertEquals(context,used,round.previousSteps+round.steps)
                    round=round.copy(stage=Stage.PLAY)
                }
            }
            assertEquals(h.name,Stage.WON,round.stage)
            scores+=line.size
            assertEquals(scores,round.scores())
            round=round.next(round.id+1)
        }
        assertEquals(18,scores.size)
        assertEquals(Round(19),round)
        println("${scores.size} holes, ${scores.sum()} strokes, $used simulated steps")
    }
}
