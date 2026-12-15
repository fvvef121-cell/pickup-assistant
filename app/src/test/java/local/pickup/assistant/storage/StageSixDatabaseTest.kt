package local.pickup.assistant.storage

import android.content.Context
import android.database.MatrixCursor
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import local.pickup.assistant.parsing.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class StageSixDatabaseTest {
    private val root = File(requireNotNull(System.getProperty("pickup.root")))
    private val book = RuleBook(File(root,"app/src/main/res/raw/pickup_rules.json").readText())
    private val food = File(root,"fixtures/stage6.txt").readLines()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun open(name: String) = Room.databaseBuilder(ctx, PickupDatabase::class.java, name)
        .addMigrations(PickupDatabase.migration3To4).addCallback(PickupDatabase.initial)
        .allowMainThreadQueries().build()
    private val now = 7 * DAY
    private fun scan(db: PickupDatabase): ScanResult = runBlocking {
        val cursor = MatrixCursor(arrayOf("_id","date","address","body"))
        food.forEachIndexed { i,s -> cursor.addRow(arrayOf<Any>(i + 1, now, "106", s)) }
        cursor.use {
            processInbox(it,planScan(now,7,true,null),db.parcels(),
                Parser(book, blocks = db.blocks().active())) {}
        }
    }

    @Test fun upgradeFromActualPreviousSchema() {
        val name = "sixUpgrade.db"
        val json = File(root,"app/schemas/local.pickup.assistant.storage.PickupDatabase/3.json").readText()
        val entities = JSONObject(json).getJSONObject("database").getJSONArray("entities")
        ctx.openOrCreateDatabase(name,0,null).use { db ->
            for (i in 0 until entities.length()) {
                val obj = entities.getJSONObject(i)
                db.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}",obj.getString("tableName")))
            }
            db.execSQL("CREATE INDEX index_parcels_receivedAt ON parcels(receivedAt)")
            db.execSQL("INSERT INTO parcels(id,pickupCode,receivedAt,status,confidence,createdAt,updatedAt) VALUES(1,'0008',4,'PICKED','test',4,4)")
            db.execSQL("INSERT INTO templates(id,name,number,definition,enabled,createdAt,updatedAt) VALUES(1,'测试','','{}',0,1,1)")
            db.execSQL("INSERT INTO receipts VALUES('source',1)")
            db.version = 3
        }
        val db = open(name)
        try {
            assertEquals(BlockRule.defaults, db.blocks().active())
            assertEquals("测试", db.templates().byId(1)?.name)
            assertEquals("0008",db.parcels().imported("source")?.pickupCode)
            assertEquals(Status.PICKED,db.parcels().byId(1)?.status)
            assertNull(db.parcels().byId(1)?.hiddenBy)
        } finally { db.close() }
    }

    @Test fun existingFoodIsHiddenAndReversible() {
        val db = open("hide.db")
        try {
            val dao = db.parcels()
            val old = Parser(book, blocks = emptyList())
            food.forEachIndexed { i,body ->
                val item = old.parse(body,"106").toIncoming(body,now,i+1L)!!
                assertEquals(ImportResult.REVIEW, dao.importOne(item))
            }
            fun visible() = runBlocking { dao.observe().first().size }
            assertEquals(2,visible())
            assertEquals(2,scan(db).hidden)
            assertEquals(0,visible())
            assertEquals(0,scan(db).hidden)
            db.blocks().save(BlockRule.defaults.first().copy(enabled=false))
            assertEquals(1,visible())
            assertEquals(1,scan(db).blocked)
            db.blocks().save(BlockRule.defaults.last().copy(words="不会命中的关键词"))
            assertEquals(2,visible())
            assertEquals(0,scan(db).blocked)
            assertEquals(2,visible())
            db.blocks().reset()
            assertEquals(2,scan(db).hidden)
        } finally { db.close() }
    }

    @Test fun newBlockedMessagesLeaveNoRecordAndCanBeRescanned() {
        val db = open("blocks.db")
        try {
            assertEquals(2,scan(db).blocked)
            assertNull(db.parcels().byId(1))
            db.blocks().save(BlockRule.defaults.first(),delete=true)
            assertEquals(1,scan(db).review)
            assertEquals(1,scan(db).repeated)
            db.blocks().save(BlockRule(name="其他", signature="小店",words="订餐"))
        } finally { db.close() }
        val again = open("blocks.db")
        try {
            assertEquals(2,again.blocks().active().size)
            assertTrue(again.blocks().active().any { it.name == "其他" })
            assertEquals(1,scan(again).blocked)
        } finally { again.close() }
    }

    @Test fun confirmedParcelProtectedFromBroadBlock() {
        val db = open("keep.db")
        try {
            val dao = db.parcels()
            val msg = food.first()
            val old = Parser(book,blocks=emptyList()).parse(msg,"106").toIncoming(msg,now,1)!!
            dao.importOne(old)
            val id = dao.imported(old.key!!)!!.id
            dao.saveManual(dao.byId(id)!!.copy(pickupCode = "0007"),now+1)
            assertEquals(0,scan(db).hidden)
            dao.setPicked(id,true,now+2)
            assertEquals(0,scan(db).hidden)
            assertNull(dao.byId(id)?.hiddenBy)
            assertEquals(Status.PICKED,dao.byId(id)?.status)
        } finally { db.close() }
    }

    @Test fun batchAllOrNothingAndUndo() {
        val db = open("batch.db")
        try {
            val dao = db.parcels()
            val rows = (1..3).map { dao.byId(dao.insert(Parcel(receivedAt = 1,pickupCode="00" + it)))!! }
            dao.setPicked(rows.last().id,true,3)
            assertTrue(runCatching { dao.pickMany(rows, 6) }.isFailure)
            assertEquals(Status.PENDING,dao.byId(rows.first().id)?.status)
            dao.pickMany(rows.take(2), 7)
            assertTrue(rows.all { dao.byId(it.id)?.status == Status.PICKED })
            dao.setPicked(rows.first().id,false,8)
            assertNull(dao.byId(rows.first().id)?.pickedUpAt)
        } finally { db.close() }
    }

    @Test fun delayedInboxLinksToEarlierBroadcastWithoutDuplicating() {
        val db = open("broadcast.db")
        try {
            val dao = db.parcels()
            val text = "【递管家】请凭取件码B1-070到松林校区一层人工货架取运单尾号为00038的包裹"
            val joined = local.pickup.assistant.smsBody(text.chunked(12).map { "106" to it })!!
            val p = Parser(book,blocks = db.blocks().active())
            val arrival = p.parse(joined, "106").toIncoming(joined,now)!!
            assertEquals(ImportResult.NEW,dao.importOne(arrival))
            val current = runBlocking { dao.observe().first().single() }
            assertNull(current.sourceMessageId)
            dao.setPicked(current.id,true,now+100)
            val cursor = MatrixCursor(arrayOf("_id","date","address","body"))
            cursor.addRow(arrayOf<Any>(88,now+300,"106",text))
            val result = runBlocking {
                cursor.use { processInbox(it,planScan(now+500,1,false,null),dao,p) {} }
            }
            assertEquals(1,result.repeated)
            val linked = runBlocking { dao.observe().first().single() }
            assertEquals(88L,linked.sourceMessageId)
            assertEquals(Status.PICKED,linked.status)
            assertTrue(linked.verifies(Original(88,now+300,"106",text)))
        } finally { db.close() }
    }

    @Test fun settingsPersistLocallyAndStartOptedOut() {
        assertFalse(ctx.options().auto)
        val chosen = Options(true,30,ThemeMode.DARK)
        ctx.setOptions(chosen)
        assertEquals(chosen,ctx.options())
        ctx.setOptions(Options())
        assertEquals(Options(),ctx.options())
    }
}
