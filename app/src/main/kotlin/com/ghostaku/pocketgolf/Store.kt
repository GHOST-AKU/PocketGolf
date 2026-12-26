package com.ghostaku.pocketgolf

import android.content.Context
import androidx.room.*
import golf.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Save(@PrimaryKey val slot: Int = 1, @Embedded val round: Round)

// Keep only the latest daily aggregate and a carried balance, never raw health records.
@Entity
data class StepWallet(
    @PrimaryKey val slot:Int=1, val day:Long=-1, val startMs:Long=0, val syncedMs:Long=0,
    val today:Long=0, val carried:Long=0, val used:Long=0
) {
    val available get()=(carried+today-used).coerceAtLeast(0)
}

@Dao
abstract class RoundDao {
    @Query("SELECT * FROM Save WHERE slot=1") abstract fun watch(): Flow<Save?>
    @Query("SELECT * FROM Save WHERE slot=1") abstract suspend fun read(): Save?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun write(save: Save)

    @Query("SELECT * FROM StepWallet WHERE slot=1") abstract fun walletFlow(): Flow<StepWallet?>
    @Query("SELECT * FROM StepWallet WHERE slot=1") abstract suspend fun wallet(): StepWallet?
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun putWallet(row:StepWallet)

    @Transaction
    open suspend fun syncSteps(day:Long, startMs:Long, now:Long, total:Long) {
        val old=wallet() ?: StepWallet()
        if (total<0 || day<old.day || now<=old.syncedMs) return
        // Replace today's cumulative figure. Re-reading 10,000 cannot add another 10,000.
        val next=if (old.day==day) old.copy(syncedMs=now,today=total)
            else StepWallet(day=day,startMs=startMs,syncedMs=now,today=total,carried=old.carried+old.today-old.used)
        putWallet(next)
    }

    // Balance and ball move in one commit. Repeated taps or an old activity cannot debit twice.
    @Transaction
    open suspend fun spend(id:Long, shot:Int):Boolean {
        val current=read()?.round ?: return false
        if (current.id!=id || current.shots!=shot || current.stage!=Stage.WALK) return false
        val account=wallet() ?: return false
        val price=current.leg().remaining
        if (price<=0 || price>account.available) return false
        putWallet(account.copy(used=account.used+price))
        write(Save(round=current.copy(stage=Stage.ARRIVED,credit=current.credit+price,
            steps=current.steps+price,source="Health Connect")))
        return true
    }

    @Transaction
    open suspend fun change(id: Long, shot: Int, transform: (Round) -> Round): Round {
        val current = read()?.round ?: Round(System.currentTimeMillis()).also { write(Save(round = it)) }
        if (current.id != id || current.shots != shot) return current
        val next = transform(current)
        if (next != current) write(Save(round = next))
        return next
    }
}

@Database(entities = [Save::class,StepWallet::class], version = 3)
abstract class GolfDb : RoomDatabase() {
    abstract fun dao(): RoundDao
    companion object {
        @Volatile private var instance: GolfDb? = null
        fun get(context: Context): RoundDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GolfDb::class.java, "golf.db")
                .addMigrations(upgradeCourse,upgradeWallet)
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
