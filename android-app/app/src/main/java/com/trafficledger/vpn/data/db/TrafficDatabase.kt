package com.trafficledger.vpn.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [TrafficAccessEntity::class],
    version = 1,
    exportSchema = true
)
abstract class TrafficDatabase : RoomDatabase() {

    abstract fun trafficAccessDao(): TrafficAccessDao

    fun reclaimSpace() {
        val db = openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
        db.execSQL("VACUUM")
    }

    companion object {
        const val DATABASE_NAME = "traffic_ledger.db"

        @Volatile
        private var instance: TrafficDatabase? = null

        fun getInstance(context: Context): TrafficDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TrafficDatabase::class.java,
                    DATABASE_NAME
                ).build().also { instance = it }
            }
        }
    }
}
