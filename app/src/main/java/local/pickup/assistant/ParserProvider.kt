package local.pickup.assistant

import android.content.Context
import local.pickup.assistant.storage.PickupDatabase
import local.pickup.assistant.parsing.Parser
import local.pickup.assistant.parsing.RuleBook

internal fun Context.localParser(): Parser {
    val json = resources.openRawResource(R.raw.pickup_rules)
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
    val db = PickupDatabase.open(this)
    return Parser(RuleBook(json), db.templates().active().map { it.rule() }, db.blocks().active())
}
