package dev.odinportal.lumen.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [GameEntity::class, SessionEntity::class, MetadataEntity::class, MetadataMatchEntity::class, GameMetadataOverrideEntity::class],
    views = [PlayStats::class],
    version = 13,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class LumenDatabase : RoomDatabase() {
    abstract fun gameDao(): GameDao
    abstract fun sessionDao(): SessionDao
    abstract fun metadataDao(): MetadataDao

    companion object {
        const val FILE_NAME = "lumen.db"

        @Volatile
        private var instance: LumenDatabase? = null

        /** Returns the process-wide database. Room opens the file lazily on the first query. */
        fun create(context: Context): LumenDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, LumenDatabase::class.java, FILE_NAME)
                    .addMigrations(*LumenMigrations.ALL)
                    .build()
                    .also { instance = it }
            }

        fun createInMemory(context: Context): LumenDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, LumenDatabase::class.java).build()
    }
}
