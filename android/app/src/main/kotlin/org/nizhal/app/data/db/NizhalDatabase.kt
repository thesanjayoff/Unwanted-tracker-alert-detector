package org.nizhal.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory

@Database(
    entities = [
        IdentityEntity::class,
        SightingEntity::class,
        ZoneEntity::class,
        LinkEventEntity::class,
        AlertEntity::class,
        EvidenceNoteEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class NizhalDatabase : RoomDatabase() {
    abstract fun identityDao(): IdentityDao
    abstract fun sightingDao(): SightingDao
    abstract fun zoneDao(): ZoneDao
    abstract fun linkEventDao(): LinkEventDao
    abstract fun alertDao(): AlertDao
    abstract fun evidenceNoteDao(): EvidenceNoteDao

    companion object {
        private const val DB_NAME = "nizhal.db"

        @Volatile
        private var instance: NizhalDatabase? = null

        fun getInstance(context: Context): NizhalDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context).also { instance = it }
            }

        private fun build(context: Context): NizhalDatabase {
            SQLiteDatabase.loadLibs(context)
            val passphrase = DbPassphraseProvider.getOrCreatePassphrase(context)
            val factory = SupportFactory(passphrase)
            return Room.databaseBuilder(context.applicationContext, NizhalDatabase::class.java, DB_NAME)
                .openHelperFactory(factory)
                .build()
        }

        /** "Clear everything now": delete the encrypted database file and
         * forget its passphrase, then drop the cached instance so the next
         * access creates a fresh, empty, newly-keyed database. */
        fun wipeAndReset(context: Context) {
            synchronized(this) {
                instance?.close()
                instance = null
                context.deleteDatabase(DB_NAME)
                DbPassphraseProvider.forgetPassphrase(context)
            }
        }
    }
}
