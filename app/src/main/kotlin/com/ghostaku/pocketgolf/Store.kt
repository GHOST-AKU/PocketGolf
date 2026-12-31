package com.ghostaku.pocketgolf

import android.content.Context
import androidx.room.*
import golf.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Save(@PrimaryKey val slot: Int = 1, @Embedded val round: Round,
    @ColumnInfo(defaultValue="''") val roundId:String)

// Keep only the latest daily aggregate and a carried balance, never raw health records.
@Entity
data class StepWallet(
    @PrimaryKey val slot:Int=1, val day:Long=-1, val startMs:Long=0, val syncedMs:Long=0,
    val today:Long=0, val carried:Long=0, val used:Long=0,
    val high:Long=0,val lastSource:String="",val counter:Long=-1,val boot:Int=-1,val period:Long=0,
    val selected:String="",val revision:Long=0
) {
    fun ledger()=StepLedger(day,startMs,syncedMs,today,carried,used,high,lastSource,counter,boot,period)
    fun withLedger(l:StepLedger)=copy(day=l.day,startMs=l.startMs,syncedMs=l.syncedMs,today=l.today,
        carried=l.carried,used=l.used,high=l.high,lastSource=l.lastSource,counter=l.counter,
        boot=l.boot,period=l.period)
    val available get()=(carried+today-used).coerceAtLeast(0)
}

@Dao
abstract class RoundDao {
    @Query("SELECT * FROM Save WHERE slot=1") abstract fun watch(): Flow<Save?>
    @Query("SELECT * FROM Save WHERE slot=1") abstract suspend fun read(): Save?
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun write(save: Save)

    @Query("SELECT * FROM StepWallet WHERE slot=1") abstract fun walletFlow(): Flow<StepWallet?>
    @Query("SELECT * FROM StepWallet WHERE slot=1") abstract suspend fun wallet(): StepWallet?
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun putWallet(row:StepWallet)

    // A revision fences late callbacks, including A -> B -> A switches.
    @Transaction
    open suspend fun selectSteps(source:String):StepWallet {
        val old=wallet() ?: StepWallet()
        if(source==old.selected) return old
        val next=old.copy(selected=source,revision=old.revision+1,counter=-1,boot=-1)
        putWallet(next)
        return next
    }

    @Query("UPDATE StepWallet SET counter=-1,boot=-1,revision=revision+1 WHERE slot=1 AND selected='phone' AND revision=:revision AND counter>=0")
    abstract suspend fun clearCounter(revision:Long)

    @Transaction
    open suspend fun importSteps(revision:Long,window:StepWindow,snapshot:StepSnapshot):Boolean {
        val old=wallet() ?: return false
        if(old.selected!=snapshot.source || old.revision!=revision) return false
        val next=old.ledger().observe(window,snapshot) ?: return false
        putWallet(old.withLedger(next))
        return true
    }

    @Query("SELECT * FROM RoundLog WHERE roundId=:id")
    abstract suspend fun journal(id:String):RoundLog?
    @Query("SELECT * FROM ShotLog WHERE shotId=:id")
    abstract suspend fun shot(id:String):ShotLog?
    @Query("SELECT * FROM WalkLog WHERE roundId=:id AND holeToken=:token AND stroke=:stroke")
    abstract suspend fun walk(id:String,token:Long,stroke:Int):WalkLog?
    @Insert protected abstract suspend fun addRound(value:RoundLog)
    @Update protected abstract suspend fun updateRound(value:RoundLog)
    @Insert protected abstract suspend fun addShot(value:ShotLog)
    @Insert protected abstract suspend fun addWalk(value:WalkLog)
    @Update protected abstract suspend fun updateWalk(value:WalkLog)

    private suspend fun startWalk(save:Save,shotId:String?,atMs:Long,clock:JournalClock) {
        val r=save.round
        val account=wallet() ?: StepWallet()
        addWalk(WalkLog(clock.id(),save.roundId,shotId,r.holeIndex,r.id,r.shots,atMs,
            account.available,account.lastSource,r.leg().remaining))
    }

    private suspend fun start(r:Round,clock:JournalClock,imported:Boolean=false):Save {
        val id=clock.id()
        val won=r.stage==Stage.WON && r.holeIndex==Bay.holes.lastIndex
        val now=clock.millis()
        addRound(RoundLog(id,Bay.CONTENT_ID,Bay.VERSION,if(imported) null else now,
            if(won) r.finish.takeIf { it>0L } else null,if(won) "COMPLETED" else "ACTIVE",
            strokes=r.scores().sum(),imported=imported))
        val save=Save(round=r,roundId=id)
        write(save)
        if(r.stage==Stage.WALK) startWalk(save,null,now,clock)
        return save
    }

    @Transaction
    open suspend fun openRound(clock:JournalClock=localClock):Save {
        val current=read() ?: return start(Round(clock.millis().coerceAtLeast(1L)),clock)
        return if(current.roundId.isEmpty()) start(current.round.restoreShore(),clock,true) else current
    }

    /** Look up the immutable receipt first. A replay after a hole change or
     * restart must not rewind the current game to the previous ball position. */
    @Transaction
    open suspend fun record(event:ConfirmedShot,clock:JournalClock=localClock):Save {
        val current=checkNotNull(read())
        val existing=shot(event.id)
        if(existing!=null) {
            if(existing!=event.entry(existing.sequence)) throw ShotConflict(event.id)
            return current
        }
        val r=current.round
        val s=event.shot
        if(current.roundId!=event.roundId || r.holeIndex!=event.holeIndex ||
            r.shots-r.penalties+1!=event.shotIndex || r.id!=s.holeToken || r.shots+1!=s.number ||
            r.stage!=Stage.PLAY || !s.swing.valid) return current
        val log=checkNotNull(journal(current.roundId))
        check(log.status=="ACTIVE")
        val next=r.settle(s,event.atMs)
        val entry=event.entry(log.lastSequence+1)
        addShot(entry)
        val complete=next.stage==Stage.WON && next.holeIndex==Bay.holes.lastIndex
        updateRound(log.copy(lastSequence=entry.sequence,strokes=next.scores().sum(),
            endedMs=if(complete) event.atMs else null,status=if(complete) "COMPLETED" else "ACTIVE"))
        val save=current.copy(round=next)
        write(save)
        if(next.stage==Stage.WALK) startWalk(save,entry.shotId,event.atMs,clock)
        return save
    }

    // Use the stored price. Balance, receipt and arrival form a single commit.
    @Transaction
    open suspend fun spend(id:Long,shot:Int,assisted:Boolean=false,clock:JournalClock=localClock):Boolean {
        val save=read() ?: return false
        val r=save.round
        if(r.id!=id || r.shots!=shot || r.stage!=Stage.WALK) return false
        val leg=walk(save.roundId,id,shot) ?: return false
        if(leg.method!="OPEN") return false
        val account=wallet() ?: StepWallet()
        val price=if(assisted) 0 else leg.price
        if(price<0 || price>account.available) return false
        val source=if(assisted) "" else account.lastSource
        if(price>0) putWallet(account.copy(used=account.used+price))
        updateWalk(leg.copy(endedMs=clock.millis(),endBalance=account.available-price,debit=price,
            method=if(assisted) "ASSIST" else "WALLET",source=source))
        write(save.copy(round=r.copy(stage=Stage.ARRIVED,credit=r.credit+price,steps=r.steps+price,
            source=source,assisted=r.assisted || assisted)))
        return true
    }

    // A transfer belongs to stroke zero at the destination tee. The old
    // hole token and the displayed quote must still match at commit time.
    @Transaction
    open suspend fun transfer(id:Long,shot:Int,quote:Int,assisted:Boolean=false,
                              clock:JournalClock=localClock):Save? {
        val save=read() ?: return null
        val r=save.round
        if(r.id!=id || r.shots!=shot) return null
        val path=r.teeWalk() ?: return null
        if(quote!=path.steps || quote<=0) return null
        val account=wallet() ?: StepWallet()
        val debit=if(assisted) 0 else quote
        if(debit>account.available) return null
        val now=clock.millis()
        val next=r.next(maxOf(now,id+1)).let {
            it.copy(previousSteps=it.previousSteps+debit,previousAid=it.previousAid || assisted)
        }
        if(debit>0) putWallet(account.copy(used=account.used+debit))
        addWalk(WalkLog(clock.id(),save.roundId,null,next.holeIndex,next.id,0,now,
            account.available,account.lastSource,quote,endedMs=now,endBalance=account.available-debit,
            debit=debit,source=if(assisted) "" else account.lastSource,
            method=if(assisted) "ASSIST" else "WALLET"))
        val arrived=save.copy(round=next)
        write(arrived)
        return arrived
    }

    @Transaction
    open suspend fun advance(id:Long,shot:Int,clock:JournalClock=localClock) {
        val save=read() ?: return
        val r=save.round
        if(r.id!=id || r.shots!=shot) return
        val next=when(r.stage) {
            Stage.ARRIVED -> r.copy(stage=Stage.PLAY)
            Stage.WON -> {
                if(r.holeIndex!=Bay.holes.lastIndex) return
                r.next(maxOf(clock.millis(),id+1))
            }
            else -> return
        }
        if(r.stage==Stage.WON && r.holeIndex==Bay.holes.lastIndex) start(next,clock)
        else write(save.copy(round=next))
    }

    @Transaction
    open suspend fun restart(expected:Save,clock:JournalClock=localClock):Save? {
        val current=read() ?: return null
        if(current!=expected) return null
        val log=checkNotNull(journal(current.roundId))
        val r=current.round
        val now=clock.millis()
        if(log.status=="ACTIVE") {
            updateRound(log.copy(status="ABANDONED",endedMs=now))
            if(r.stage==Stage.WALK) {
                val leg=checkNotNull(walk(current.roundId,r.id,r.shots))
                updateWalk(leg.copy(method="ABANDONED",endedMs=now,endBalance=wallet()?.available ?: 0L))
            }
        }
        return start(Round(maxOf(now,r.id+1)),clock)
    }
}

@Database(entities = [Save::class,StepWallet::class,RoundLog::class,ShotLog::class,WalkLog::class], version = 4)
abstract class GolfDb : RoomDatabase() {
    abstract fun dao(): RoundDao
    companion object {
        @Volatile private var instance: GolfDb? = null
        fun get(context: Context): RoundDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GolfDb::class.java, "golf.db")
                .addMigrations(upgradeCourse,upgradeWallet,upgradeLedger)
                .build().also { instance = it }
        }).dao()
    }
}

// The existing 30 m round becomes hole one. Never drop the step ledger on upgrade.
internal val upgradeCourse = object : androidx.room.migration.Migration(1,2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        for (column in listOf("holeIndex","previousSteps","penalties","previousAid"))
            db.execSQL("ALTER TABLE Save ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
        for (column in listOf("previousScores","penalty"))
            db.execSQL("ALTER TABLE Save ADD COLUMN $column TEXT NOT NULL DEFAULT ''")
        // 0.2 had no water. Bring any legacy position inside the playable centre strip
        // only when it would now be in the lake or outside the new boundary.
        for ((x,y) in listOf("x" to "y","fromX" to "fromY")) {
            db.execSQL("UPDATE Save SET $x=0, $y=max(0,min(40,$y)) WHERE abs($x)>24 OR $y < -10.8 " +
                "OR $y > 40.8 OR (($x-16)*($x-16)/64.0+($y-14)*($y-14)/44.89)<=1")
        }
    }
}


internal val upgradeWallet = object : androidx.room.migration.Migration(2,3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS StepWallet (slot INTEGER NOT NULL PRIMARY KEY, " +
            "day INTEGER NOT NULL, startMs INTEGER NOT NULL, syncedMs INTEGER NOT NULL, " +
            "today INTEGER NOT NULL, carried INTEGER NOT NULL, used INTEGER NOT NULL)")
    }
}

internal val upgradeLedger = object : androidx.room.migration.Migration(3,4) {
    override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase) {
        for(column in listOf("high","period","revision"))
            db.execSQL("ALTER TABLE StepWallet ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
        for(column in listOf("counter","boot"))
            db.execSQL("ALTER TABLE StepWallet ADD COLUMN $column INTEGER NOT NULL DEFAULT -1")
        for(column in listOf("selected","lastSource"))
            db.execSQL("ALTER TABLE StepWallet ADD COLUMN $column TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE StepWallet SET high=today,period=startMs,selected='hc',lastSource='hc' WHERE syncedMs>0")
        addJournal(db)
    }
}
