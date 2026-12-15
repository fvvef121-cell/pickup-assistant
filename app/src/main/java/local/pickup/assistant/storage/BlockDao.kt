package local.pickup.assistant.storage

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import local.pickup.assistant.parsing.BlockRule

@Dao
internal abstract class BlockDao {
    @Query("SELECT * FROM block_rules ORDER BY id")
    abstract fun observe(): Flow<List<BlockRule>>
    @Query("SELECT * FROM block_rules WHERE enabled = 1 ORDER BY id")
    abstract fun active(): List<BlockRule>
    @Insert abstract fun insert(rule: BlockRule): Long
    @Update abstract fun update(rule: BlockRule): Int
    @Delete abstract fun remove(rule: BlockRule): Int
    @Query("UPDATE parcels SET hiddenBy = NULL WHERE hiddenBy = :id")
    abstract fun restore(id: Long)
    @Query("DELETE FROM block_rules") abstract fun clear()
    @Query("UPDATE parcels SET hiddenBy = NULL WHERE hiddenBy IS NOT NULL") abstract fun restoreAll()

    @Transaction
    open fun save(rule: BlockRule, delete: Boolean = false) {
        val item = rule.cleaned()
        require(item.invalid() == null)
        if (item.id == 0L) {
            require(!delete)
            insert(item)
        } else {
            check((if (delete) remove(item) else update(item)) == 1)
            restore(item.id)
        }
    }

    @Transaction
    open fun reset() {
        restoreAll()
        clear()
        BlockRule.defaults.forEach { insert(it) }
    }
}
