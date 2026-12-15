package local.pickup.assistant.storage

import android.content.Context
import local.pickup.assistant.parsing.BlockRule
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Parcel::class, Receipt::class, Checkpoint::class, RuleRow::class, BlockRule::class], version = 4, exportSchema = true)
internal abstract class PickupDatabase : RoomDatabase() {
    abstract fun blocks(): BlockDao
    abstract fun templates(): TemplateDao
    abstract fun parcels(): ParcelDao

    companion object {
        val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_parcels_receivedAt ON parcels(receivedAt)")
            }
        }

        val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS templates (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                    "number TEXT NOT NULL, definition TEXT NOT NULL, enabled INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, previous TEXT)")
            }
        }

        private fun seedBlocks(db: SupportSQLiteDatabase) {
            BlockRule.defaults.forEach {
                db.execSQL("INSERT INTO block_rules (id,name,signature,number,words,enabled) VALUES (?,?,?,?,?,1)",
                    arrayOf<Any>(it.id, it.name, it.signature, it.number, it.words))
            }
        }
        val initial = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) = seedBlocks(db)
        }
        val migration3To4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE parcels ADD COLUMN hiddenBy INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS block_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "name TEXT NOT NULL, signature TEXT NOT NULL, number TEXT NOT NULL, words TEXT NOT NULL, enabled INTEGER NOT NULL)")
                seedBlocks(db)
            }
        }
        @Volatile private var instance: PickupDatabase? = null

        fun open(context: Context): PickupDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, PickupDatabase::class.java, "pickup.db"
            ).addMigrations(migration1To2, migration2To3, migration3To4).addCallback(initial).build().also { instance = it }
        }
    }
}
