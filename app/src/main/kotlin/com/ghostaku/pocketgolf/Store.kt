package com.ghostaku.pocketgolf

import android.content.Context
import androidx.room.*
import golf.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Save(@PrimaryKey val slot: Int = 1, @Embedded val round: Round)

@Dao
abstract class RoundDao {
    @Query("SELECT * FROM Save WHERE slot=1") abstract fun watch(): Flow<Save?>
    @Query("SELECT * FROM Save WHERE slot=1") abstract suspend fun read(): Save?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun write(save: Save)

    @Transaction
    open suspend fun change(id: Long, shot: Int, transform: (Round) -> Round): Round {
        val current = read()?.round ?: Round(System.currentTimeMillis()).also { write(Save(round = it)) }
        if (current.id != id || current.shots != shot) return current
        val next = transform(current)
        if (next != current) write(Save(round = next))
        return next
    }
}

@Database(entities = [Save::class], version = 2)
abstract class GolfDb : RoomDatabase() {
    abstract fun dao(): RoundDao
    companion object {
        @Volatile private var instance: GolfDb? = null
        fun get(context: Context): RoundDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GolfDb::class.java, "golf.db")
                .addMigrations(upgradeCourse)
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
