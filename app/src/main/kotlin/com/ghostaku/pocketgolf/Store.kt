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

@Database(entities = [Save::class], version = 1)
abstract class GolfDb : RoomDatabase() {
    abstract fun dao(): RoundDao
    companion object {
        @Volatile private var instance: GolfDb? = null
        fun get(context: Context): RoundDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GolfDb::class.java, "golf.db")
                .build().also { instance = it }
        }).dao()
    }
}
