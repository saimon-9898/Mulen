package app.yokai.reader.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        UserAccountEntity::class,
        MediaItemEntity::class,
        HistoryEntity::class,
        BookmarkEntity::class,
        LinkedDeviceEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class YokaiDatabase : RoomDatabase() {
    abstract fun yokaiDao(): YokaiDao

    companion object {
        @Volatile
        private var INSTANCE: YokaiDatabase? = null

        fun getInstance(context: Context): YokaiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    YokaiDatabase::class.java,
                    "yokai_reader.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
