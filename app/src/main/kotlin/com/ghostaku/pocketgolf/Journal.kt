package com.ghostaku.pocketgolf

import android.os.SystemClock
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import golf.*
import java.util.UUID

/** The UUID spans the whole 18-hole session. Save.round.id remains a legacy
 * per-hole token for rejecting gestures made against a stale screen. */
@Entity
data class RoundLog(
    @PrimaryKey val roundId:String, val courseId:String,val courseVersion:Int,
    val startedMs:Long?,val endedMs:Long?=null,val status:String="ACTIVE",
    val lastSequence:Int=0,val strokes:Int=0,val imported:Boolean=false
)

@Entity(foreignKeys=[ForeignKey(entity=RoundLog::class,parentColumns=["roundId"],childColumns=["roundId"])],
    indices=[Index(value=["roundId","sequence"],unique=true),
        Index(value=["roundId","holeIndex","shotIndex"],unique=true)])
data class ShotLog(
    @PrimaryKey val shotId:String,val roundId:String,val sequence:Int,
    val holeIndex:Int,val shotIndex:Int,val holeToken:Long,val stroke:Int,
    val atMs:Long,val elapsedNs:Long,val algorithm:Int,val club:String,val touch:Boolean,
    val startX:Double,val startY:Double,val endX:Double,val endY:Double,
    val aim:Double,val speed:Double,val elevation:Double,val offset:Double,
    val backspin:Double,val sidespin:Double,val carry:Double,val roll:Double,
    val lie:String,val cup:String,val inCup:Boolean,val penalty:Boolean
)

@Entity(foreignKeys=[
    ForeignKey(entity=RoundLog::class,parentColumns=["roundId"],childColumns=["roundId"]),
    ForeignKey(entity=ShotLog::class,parentColumns=["shotId"],childColumns=["shotId"])],
    indices=[Index(value=["roundId","holeToken","stroke"],unique=true),Index(value=["shotId"],unique=true)])
data class WalkLog(
    @PrimaryKey val walkSessionId:String,val roundId:String,val shotId:String?,
    val holeIndex:Int,val holeToken:Long,val stroke:Int,val startedMs:Long,
    val startBalance:Long,val startSource:String,val price:Int,
    val endedMs:Long?=null,val endBalance:Long?=null,val debit:Int=0,
    val source:String="",val method:String="OPEN"
)

class JournalClock(
    private val generator:()->UUID=UUID::randomUUID,
    val millis:()->Long=System::currentTimeMillis,
    val elapsed:()->Long=SystemClock::elapsedRealtimeNanos
) {
    fun id()=generator().also { require(it.version()==4 && it.variant()==2) }.toString()
}
val localClock=JournalClock()

class ShotConflict(id:String):IllegalStateException("Conflicting shot $id")

/** One object per arm, no allocation per sensor sample. Only accept a completed
 * physical/touch strike for the exact position that was armed. */
class StrokeGate(private val save:Save,private val clock:JournalClock=localClock) {
    private var closed=false
    fun cancel() { closed=true }
    fun confirm(shot:Shot,aim:Double):ConfirmedShot? {
        val r=save.round
        if(closed || !shot.swing.valid || r.stage!=Stage.PLAY || r.id<=0 || save.roundId.isEmpty() ||
            r.id!=shot.holeToken || shot.number!=r.shots+1 || shot.path.isEmpty()) return null
        closed=true
        return ConfirmedShot(clock.id(),save.roundId,r.holeIndex,r.shots-r.penalties+1,
            clock.millis(),clock.elapsed(),aim,shot)
    }
}

data class ConfirmedShot(val id:String,val roundId:String,val holeIndex:Int,val shotIndex:Int,
    val atMs:Long,val elapsedNs:Long,val aim:Double,val shot:Shot) {
    fun entry(sequence:Int):ShotLog {
        val s=shot
        val launch=s.launch
        val start=s.path.first()
        val end=s.path.last()
        return ShotLog(id,roundId,sequence,holeIndex,shotIndex,s.holeToken,s.number,atMs,elapsedNs,
            SimulationCore.ALGORITHM,s.club.name,s.touch,start.x,start.y,end.x,end.y,aim,
            launch.speed,launch.elevation,launch.offset,launch.backspin,launch.sidespin,
            s.carry,s.roll,s.lie.name,s.cupResult.name,s.inCup,s.lie.penalty)
    }
}

internal fun addJournal(db:SupportSQLiteDatabase) {
    // Attach one ID on first transactional open. Do not fabricate a historical
    // stroke sequence or dates for an imported v3 scorecard.
    db.execSQL("ALTER TABLE Save ADD COLUMN roundId TEXT NOT NULL DEFAULT ''")
    db.execSQL("""CREATE TABLE RoundLog (
        roundId TEXT NOT NULL PRIMARY KEY,courseId TEXT NOT NULL,courseVersion INTEGER NOT NULL,
        startedMs INTEGER,endedMs INTEGER,status TEXT NOT NULL,lastSequence INTEGER NOT NULL,
        strokes INTEGER NOT NULL,imported INTEGER NOT NULL)""")
    db.execSQL("""CREATE TABLE ShotLog (
        shotId TEXT NOT NULL PRIMARY KEY,roundId TEXT NOT NULL,sequence INTEGER NOT NULL,
        holeIndex INTEGER NOT NULL,shotIndex INTEGER NOT NULL,holeToken INTEGER NOT NULL,stroke INTEGER NOT NULL,
        atMs INTEGER NOT NULL,elapsedNs INTEGER NOT NULL,algorithm INTEGER NOT NULL,club TEXT NOT NULL,
        touch INTEGER NOT NULL,startX REAL NOT NULL,startY REAL NOT NULL,endX REAL NOT NULL,endY REAL NOT NULL,
        aim REAL NOT NULL,speed REAL NOT NULL,elevation REAL NOT NULL,offset REAL NOT NULL,backspin REAL NOT NULL,
        sidespin REAL NOT NULL,carry REAL NOT NULL,roll REAL NOT NULL,lie TEXT NOT NULL,cup TEXT NOT NULL,
        inCup INTEGER NOT NULL,penalty INTEGER NOT NULL,FOREIGN KEY(roundId) REFERENCES RoundLog(roundId))""")
    db.execSQL("CREATE UNIQUE INDEX index_ShotLog_roundId_sequence ON ShotLog(roundId,sequence)")
    db.execSQL("CREATE UNIQUE INDEX index_ShotLog_roundId_holeIndex_shotIndex ON ShotLog(roundId,holeIndex,shotIndex)")
    db.execSQL("""CREATE TABLE WalkLog (
        walkSessionId TEXT NOT NULL PRIMARY KEY,roundId TEXT NOT NULL,shotId TEXT,
        holeIndex INTEGER NOT NULL,holeToken INTEGER NOT NULL,stroke INTEGER NOT NULL,startedMs INTEGER NOT NULL,
        startBalance INTEGER NOT NULL,startSource TEXT NOT NULL,price INTEGER NOT NULL,endedMs INTEGER,
        endBalance INTEGER,debit INTEGER NOT NULL,source TEXT NOT NULL,method TEXT NOT NULL,
        FOREIGN KEY(roundId) REFERENCES RoundLog(roundId),FOREIGN KEY(shotId) REFERENCES ShotLog(shotId))""")
    db.execSQL("CREATE UNIQUE INDEX index_WalkLog_roundId_holeToken_stroke ON WalkLog(roundId,holeToken,stroke)")
    db.execSQL("CREATE UNIQUE INDEX index_WalkLog_shotId ON WalkLog(shotId)")
}
