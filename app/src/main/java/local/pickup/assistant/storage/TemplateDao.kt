package local.pickup.assistant.storage

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import local.pickup.assistant.parsing.CustomRule
import org.json.JSONObject

@Entity(tableName = "templates")
internal data class RuleRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val number: String, val definition: String, val enabled: Boolean,
    val createdAt: Long, val updatedAt: Long, val previous: String? = null
) {
    fun rule() = CustomRule.decode(id, name, number, definition)
    fun snapshot() = JSONObject().put("name", name).put("number", number)
        .put("definition", definition).toString()
}

@Dao
internal abstract class TemplateDao {
    @Query("SELECT * FROM templates ORDER BY updatedAt DESC, id DESC")
    abstract fun observe(): Flow<List<RuleRow>>

    @Query("SELECT * FROM templates WHERE enabled = 1 ORDER BY id")
    abstract fun active(): List<RuleRow>

    @Query("SELECT * FROM templates WHERE id = :id")
    abstract fun byId(id: Long): RuleRow?

    @Insert
    abstract fun insert(row: RuleRow): Long

    @Update
    abstract fun update(row: RuleRow): Int

    @Query("DELETE FROM templates") abstract fun clear()

    @Delete
    abstract fun delete(row: RuleRow): Int

    @Query("UPDATE templates SET enabled = 0, updatedAt = MAX(updatedAt + 1, :now) WHERE enabled = 1")
    abstract fun restoreDefaults(now: Long)

    @Transaction
    open fun save(rule: CustomRule, expected: RuleRow?, now: Long): Long {
        require(rule.name.isNotBlank() && rule.name.length <= 40 && rule.number.length <= 64)
        if (expected == null) return insert(RuleRow(name = rule.name, number = rule.number,
            definition = rule.encode(), enabled = true, createdAt = now, updatedAt = now))
        check(byId(expected.id) == expected)
        check(update(expected.copy(name = rule.name, number = rule.number, definition = rule.encode(),
            enabled = true, updatedAt = maxOf(expected.updatedAt + 1, now), previous = expected.snapshot())) == 1)
        return expected.id
    }

    @Transaction
    open fun toggle(row: RuleRow, now: Long) {
        check(byId(row.id) == row)
        check(update(row.copy(enabled = !row.enabled, updatedAt = maxOf(row.updatedAt + 1, now))) == 1)
    }

    @Transaction
    open fun undo(row: RuleRow, now: Long) {
        check(byId(row.id) == row)
        val old = JSONObject(requireNotNull(row.previous))
        check(update(row.copy(name = old.getString("name"), number = old.getString("number"),
            definition = old.getString("definition"), updatedAt = maxOf(row.updatedAt + 1, now),
            previous = row.snapshot())) == 1)
    }
}
