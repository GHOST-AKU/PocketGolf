package com.ghostaku.pocketgolf

import golf.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric

class BayTest : CanvasTest() {
    @Test fun bayTour() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round!=null }
                touch=true
                fun hit(velocity:Double=club.reference) {
                    advance(90)
                    tap(.738f)
                    assertEquals(Panel.TOUCH,panel)
                    tap(.5f)
                    waitUntil { meter.phase==Phase.ARMED }
                    if (velocity==club.reference) tap(.5f) else { pull(velocity); release() }
                    assertEquals(Panel.FLIGHT,panel)
                    waitUntil { panel==Panel.MAP || panel==Panel.REVIEW }
                    advance(700)
                }
                val start=round
                tap(.965f,.16f)
                assertEquals(Panel.BAG,panel)
                capture("bay-bag")
                tap(.793f)
                assertTrue(practice)
                hit()
                assertEquals(Panel.REVIEW,panel)
                assertEquals(start,round)
                capture("bay-review")
                rehearse(false)
                reduced=true
                advance(100)
                repeat(3) { i ->
                    assertEquals(i,round!!.holeIndex)
                    guide()
                    advance(120)
                    capture("bay-atlas-$i")
                    cancel()
                    advance(120)
                    capture("bay-tee-$i")
                    if (i==1) {
                        hit()
                        assertEquals(2,round!!.shots)
                        assertEquals("落水",round!!.penalty)
                        capture("bay-water")
                    }
                    var count=0
                    while (round!!.stage!=Stage.WON && count<12) {
                        var pace=1.0
                        when {
                            round!!.putt() -> {
                                choose(Club.PUTTER)
                                aim=Math.toRadians(listOf(0.0,1.6,-.6)[i])
                                pace=listOf(.51,.60,.70)[i]
                            }
                            i==1 && count==0 -> aim=Math.toRadians(-12.0)
                            i==2 && count==0 -> aim=Math.toRadians(2.0)
                            i==2 && count==1 -> { choose(Club.IRON7); aim=Math.toRadians(15.0) }
                            i!=0 -> { choose(Club.IRON9); pace=.90 }
                        }
                        advance(100)
                        if (i==1 && count==0) capture("bay-aim")
                        if (i==2 && count==1) capture("bay-layup")
                        hit(pace)
                        val after=round!!
                        if (after.stage==Stage.WALK) {
                            if (i==2 && count==1) capture("bay-route")
                            assist()
                            waitUntil { round!!.stage==Stage.ARRIVED }
                            advance(180)
                            tap(.5f)
                            waitUntil { round!!.stage==Stage.PLAY }
                        }
                        count++
                    }
                    assertEquals(Stage.WON,round!!.stage)
                    assertEquals(i+1,round!!.scores().size)
                    capture("bay-score-$i")
                    tap(.5f)
                    waitUntil { panel==Panel.TRANSFER }
                    crossToTee(round!!.teeWalk()!!,true)
                    waitUntil { round!!.stage==Stage.PLAY }
                }
                assertEquals(3,round!!.holeIndex)
                assertEquals(0,round!!.shots)
            }
        }
    }
}

class UpgradeTest : CanvasTest() {
    @Test fun migrateActiveWalkFromSingleHole() {
        val ctx=org.robolectric.RuntimeEnvironment.getApplication()
        ctx.openOrCreateDatabase("golf.db",0,null).use { db ->
            val json=org.json.JSONObject(java.io.File("schemas/com.ghostaku.pocketgolf.GolfDb/1.json").readText())
            val sql=json.getJSONObject("database").getJSONArray("entities").getJSONObject(0).getString("createSql")
            db.execSQL(sql.replace("\${TABLE_NAME}","Save"))
            db.execSQL("INSERT INTO Save VALUES (1,341,'WALK',1,0,24.8,0,0,15,15,0,'counter',1,10,300,200,0,1,1)")
            db.version=1
        }
        Robolectric.buildActivity(MainActivity::class.java).setup().use { ctrl ->
            with(ctrl.get()) {
                waitUntil { round!=null }
                assertEquals(Stage.WALK,round!!.stage)
                assertEquals(0,round!!.holeIndex)
                assertEquals(15,round!!.steps)
                assertEquals(24,round!!.leg().remaining)
                assertEquals(1,round!!.shots)
                assertEquals("",round!!.previousScores)
            }
        }
    }
}
