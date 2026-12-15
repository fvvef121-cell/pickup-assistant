package local.pickup.assistant.storage

import android.content.Context
import android.database.MatrixCursor
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import local.pickup.assistant.parsing.*
import androidx.room.Room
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
class DatabaseTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun open(name: String) = Room.databaseBuilder(context, PickupDatabase::class.java, name)
        .addMigrations(PickupDatabase.migration1To2, PickupDatabase.migration2To3, PickupDatabase.migration3To4).addCallback(PickupDatabase.initial).allowMainThreadQueries().build()

    @Test fun persistsAcrossClose() {
        val first = open("reopen.db")
        val id = first.parcels().insert(Parcel(receivedAt = 100, pickupCode = "0080", trackingTail = "0001"))
        first.close()
        val second = open("reopen.db")
        try {
            val parcel = second.parcels().byId(id)!!
            assertEquals("0080", parcel.pickupCode)
            assertEquals("0001", parcel.trackingTail)
        } finally { second.close() }
    }

    private val root = File(requireNotNull(System.getProperty("pickup.root")))
    private val parser = Parser(RuleBook(File(root, "app/src/main/res/raw/pickup_rules.json").readText()))
    private val text = "【递管家】您的包裹:*00072已到松林校区东侧自助区，请用A8-1-007到人工货架取包裹。"
    private val now = 50L * DAY
    private fun message(id: Long?, body: String = text, time: Long = now) =
        parser.parse(body, "example").toIncoming(body, time, id, time)!!

    @Test fun idempotentScanAndPickedStateSurviveClose() {
        val db = open("picked.db")
        val dao = db.parcels()
        assertEquals(ImportResult.NEW, dao.importOne(message(1)))
        dao.setPicked(1, true, now + 1)
        assertEquals(ImportResult.DUPLICATE, dao.importOne(message(1)))
        assertEquals(ImportResult.DUPLICATE, dao.importOne(message(2, text + "请及时取件。")))
        assertEquals(ImportResult.DUPLICATE, dao.importOne(message(null)))
        db.close()
        val second = open("picked.db")
        try {
            val data = second.parcels()
            assertEquals(Status.PICKED, data.byId(1)!!.status)
            assertEquals(now + 1, data.byId(1)!!.pickedUpAt)
            assertNull(data.byId(2))
            data.setPicked(1, false, now + 2)
            assertEquals(Status.PENDING, data.byId(1)!!.status)
            assertNull(data.byId(1)!!.pickedUpAt)
        } finally { second.close() }
    }

    @Test fun sameCodeDifferentLocationsTailsAndTimesStayDistinct() {
        val db = open("distinct.db")
        try {
            val dao = db.parcels()
            assertEquals(ImportResult.NEW, dao.importOne(message(1)))
            assertEquals(ImportResult.NEW, dao.importOne(message(2, text.replace("东侧","西侧"))))
            assertEquals(ImportResult.NEW, dao.importOne(message(3, text.replace("00072","00073"))))
            assertEquals(ImportResult.NEW, dao.importOne(message(4, time = now + MATCH_WINDOW + 1)))
            assertNotNull(dao.byId(4))
        } finally { db.close() }
    }

    @Test fun changedCodeAndAmbiguousResendsAreNotMerged() {
        val db = open("review.db")
        try {
            val dao = db.parcels()
            dao.importOne(message(1))
            dao.setPicked(1, true, now + 10)
            val other = message(2, text.replace("A8-1-007","0002"))
            assertEquals(ImportResult.REVIEW, dao.importOne(other))
            assertEquals(ImportResult.DUPLICATE, dao.importOne(other))
            assertEquals("A8-1-007", dao.byId(1)!!.pickupCode)
            assertEquals(Status.PICKED, dao.byId(1)!!.status)
            val review = dao.byId(2)!!
            assertEquals(Status.REVIEW, review.status)
            assertTrue(runCatching { dao.setPicked(2, true, now) }.isFailure)
            dao.saveManual(review.copy(pickupCode = "0003"), now + 20)
            assertEquals(Status.PENDING, dao.byId(2)!!.status)
            assertTrue(runCatching { dao.saveManual(review, now) }.isFailure)
            val noTail = "【菜鸟驿站】快递已到松林站，取件码0012"
            assertEquals(ImportResult.NEW, dao.importOne(message(3, noTail)))
            assertEquals(ImportResult.REVIEW, dao.importOne(message(4, noTail)))
            assertEquals(ImportResult.DUPLICATE, dao.importOne(message(null, noTail)))
            assertNull(dao.byId(5))
        } finally { db.close() }
    }

    @Test fun deletesSurviveRescanUntilExplicitReset() {
        val db = open("delete.db")
        try {
            val dao = db.parcels()
            dao.importOne(message(1))
            dao.saveCheckpoint(Checkpoint(0, now, 1))
            dao.remove(dao.byId(1)!!)
            assertNull(dao.byId(1))
            assertEquals(ImportResult.DUPLICATE, dao.importOne(message(1)))
            dao.clear()
            assertNull(dao.checkpoint())
            assertEquals(ImportResult.NEW, dao.importOne(message(1)))
        } finally { db.close() }
    }

    @Test fun persistedPasteCanBindSystemIdWithoutResettingStatus() {
        val db = open("paste.db")
        try {
            val dao = db.parcels()
            assertEquals(ImportResult.NEW, dao.importOne(message(null)))
            assertEquals(ImportResult.DUPLICATE, dao.importOne(message(null)))
            dao.setPicked(1, true, now + 5)
            assertEquals(ImportResult.DUPLICATE, dao.importOne(message(500)))
            val row = dao.byId(1)!!
            assertEquals(500L, row.sourceMessageId)
            assertEquals(Status.PICKED, row.status)
            assertEquals("00072", row.trackingTail)
            assertEquals("递管家", row.smsProvider)
        } finally { db.close() }
    }

    @Test fun realSqlMigrationPreservesExistingRowsAndReceipts() {
        val name = "upgrade.db"
        val json = File(root, "app/schemas/local.pickup.assistant.storage.PickupDatabase/1.json").readText()
        val entities = JSONObject(json).getJSONObject("database").getJSONArray("entities")
        context.openOrCreateDatabase(name, 0, null).use { db ->
            for (i in 0 until entities.length()) {
                val obj = entities.getJSONObject(i)
                db.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}", obj.getString("tableName")))
            }
            db.execSQL("INSERT INTO parcels(id,pickupCode,trackingTail,receivedAt,status,confidence,createdAt,updatedAt,pickedUpAt) VALUES(1,'00A','0002',4,'PICKED','test',4,9,9)")
            db.execSQL("INSERT INTO receipts VALUES('original',1)")
            db.version = 1
        }
        val db = open(name)
        try {
            val row = db.parcels().byId(1)!!
            assertEquals("00A", row.pickupCode)
            assertEquals("0002", row.trackingTail)
            assertEquals(Status.PICKED, row.status)
            assertEquals(9L, row.pickedUpAt)
            assertTrue(db.parcels().seen("original"))
            assertEquals(4, db.openHelper.writableDatabase.version)
        } finally { db.close() }
    }

    private fun inbox() = MatrixCursor(arrayOf("_id","date","address","body")).apply {
        addRow(arrayOf<Any>(1, now - 20, "demo", text))
        addRow(arrayOf<Any>(2, now - 10, "demo", "【顺丰】验证码000000"))
        addRow(arrayOf<Any>(3, now, "demo", "【丰巢】快递已到，开柜码0034，另一个取件码A0-09。"))
    }

    @Test fun interruptedScanCanReplayAndSkipOtp() {
        val db = open("scan.db")
        try {
            val dao = db.parcels()
            val plan = planScan(now, 7, false, null)
            var checks = 0
            val failure = runCatching {
                runBlocking { inbox().use { processInbox(it, plan, dao, parser) {
                    if (++checks == 2) throw SecurityException()
                } } }
            }
            assertTrue(failure.exceptionOrNull() is SecurityException)
            assertNull(dao.checkpoint())
            val result = runBlocking { inbox().use { processInbox(it, plan, dao, parser) {} } }
            assertEquals(1, result.repeated)
            assertEquals(1, result.skipped)
            assertEquals(1, result.review)
            assertEquals(3L, dao.checkpoint()!!.maxId)
            assertNotNull(planScan(now + 1, 7, false, dao.checkpoint()).last)
            assertNull(planScan(now + 1, 30, false, dao.checkpoint()).last)
            assertNull(planScan(now + 1, 7, true, dao.checkpoint()).last)
            assertNull(dao.byId(3))
        } finally { db.close() }
    }

    @Test fun editingDoesNotBreakPastedSourceIdentity() {
        val db = open("edits.db")
        try {
            val dao = db.parcels()
            val original = message(null)
            dao.importOne(original)
            val edited = dao.byId(1)!!.copy(pickupLocation = "南侧", trackingTail = "00007", pickupCode = "003")
            dao.saveManual(edited, now + 12)
            assertEquals(ImportResult.DUPLICATE, dao.importOne(original))
            assertEquals(ImportResult.DUPLICATE, dao.importOne(message(800)))
            val kept = dao.byId(1)!!
            assertEquals("南侧", kept.pickupLocation)
            assertEquals("003", kept.pickupCode)
            assertEquals("00007", kept.trackingTail)
            assertNull(dao.byId(2))
        } finally { db.close() }
    }

    @Test fun sqlWindowCoversLateIdsAndBoundaryButNotOldOrFutureRows() {
        context.openOrCreateDatabase("provider.db", 0, null).use { provider ->
            provider.execSQL("CREATE TABLE inbox(_id INTEGER PRIMARY KEY, date INTEGER)")
            fun add(id: Long, date: Long) = provider.execSQL("INSERT INTO inbox VALUES(?,?)", arrayOf<Any>(id, date))
            add(1, now - 2 * DAY)
            add(2, now - 600_000)
            add(3, now - 600_001)
            add(4, now + 50)
            add(10, now - DAY)
            add(11, now - 8 * DAY)
            add(12, now + 120)
            val scan = planScan(now + 60, 7, false, Checkpoint(now - 7 * DAY, now, 4))
            val ids = mutableListOf<Long>()
            provider.rawQuery("SELECT _id FROM inbox WHERE " + scan.filter + " ORDER BY _id", scan.args).use {
                while (it.moveToNext()) ids += it.getLong(0)
            }
            assertEquals(listOf(2L, 4L, 10L), ids)
            assertNull(planScan(now - 1, 7, false, scan.last).last)
        }
    }

    @Test fun sameCodeAtDifferentStationsAndIndependentManualParcels() {
        val db = open("stations.db")
        try {
            val dao = db.parcels()
            val first = "【菜鸟驿站】您的中通快递包裹已由松林店免费暂存，请18:00前到站凭“0001”领取。地址：东路1号"
            assertEquals(ImportResult.NEW, dao.importOne(message(20, first)))
            assertEquals(ImportResult.NEW, dao.importOne(message(21, first.replace("松林店","新山店"))))
            assertEquals("松林店", dao.byId(1)!!.stationName)
            assertEquals("新山店", dao.byId(2)!!.stationName)
            assertEquals("18:00", dao.byId(2)!!.pickupDeadline)
            val manual = Parcel(receivedAt = now, pickupCode = "0001")
            assertNotEquals(dao.saveManual(manual, now), dao.saveManual(manual, now))
            assertTrue(runCatching { dao.saveManual(manual.copy(pickupCode = " "), now) }.isFailure)
        } finally { db.close() }
    }

    @Test fun simultaneousImportsOnlyCreateOneRow() {
        val db = open("concurrent.db")
        val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val dao = db.parcels()
            val one = message(77)
            val jobs = List(8) { workers.submit<ImportResult> { dao.importOne(one) } }
            val results = jobs.map { it.get(15, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals(1, results.count { it == ImportResult.NEW })
            assertEquals(7, results.count { it == ImportResult.DUPLICATE })
            assertNull(dao.byId(2))
        } finally { workers.shutdownNow(); db.close() }
    }

    @Test fun skipNonParcelsAndDoNotMutatePickedNotifications() {
        val db = open("protect.db")
        try {
            val dao = db.parcels()
            for (body in listOf("明天见", "【顺丰】验证码000000", "【丰巢】点击领取优惠券，退订回T", "开会，凭9999领取礼物")) {
                assertNull(parser.parse(body).toIncoming(body, now))
            }
            dao.importOne(message(100))
            assertEquals(ImportResult.REVIEW, dao.importOne(message(101, "【中通】您的快递包裹已领取")))
            assertEquals(Status.PENDING, dao.byId(1)!!.status)
            assertEquals(Status.REVIEW, dao.byId(2)!!.status)
        } finally { db.close() }
    }
    @Test fun versionTwoUpgradeAndRuleLifecycle() {
        val name = "templates.db"
        val json = File(root, "app/schemas/local.pickup.assistant.storage.PickupDatabase/2.json").readText()
        val entities = JSONObject(json).getJSONObject("database").getJSONArray("entities")
        context.openOrCreateDatabase(name, 0, null).use { db ->
            for (i in 0 until entities.length()) {
                val obj = entities.getJSONObject(i)
                db.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}", obj.getString("tableName")))
            }
            db.execSQL("CREATE INDEX index_parcels_receivedAt ON parcels(receivedAt)")
            db.execSQL("INSERT INTO parcels(id,pickupCode,receivedAt,status,confidence,createdAt,updatedAt) VALUES(1,'0012',4,'PENDING','test',4,4)")
            db.execSQL("INSERT INTO scan_checkpoint (fromTime,untilTime,maxId,id) VALUES(1,10,8,1)")
            db.execSQL("INSERT INTO receipts VALUES('old',1)")
            db.version = 2
        }
        val text = "【橙子驿站】包裹已入库，领取凭条A8-2。"
        val start = text.indexOf("A8-2")
        val rule = parser.tryRule(Example(text), mapOf(Field.CODE to (start until start+4)), "橙子", null, emptyList())
        assertTrue(rule.passed)
        val first = open(name)
        val id = try {
            assertEquals("0012", first.parcels().byId(1)?.pickupCode)
            assertTrue(first.parcels().seen("old"))
            assertEquals(8L, first.parcels().checkpoint()?.maxId)
            first.templates().save(rule.rule, null, now)
        } finally { first.close() }
        val db = open(name)
        try {
            val dao = db.templates()
            fun current() = dao.byId(id)!!
            fun parse() = parser.withRules(dao.active().map { it.rule() }).parse(text.replace("A8-2", "0082"))
            assertEquals("0082", parse().code)
            dao.save(current().rule().copy(name = "改名", number = "10600"), current(), now)
            assertNull(parse().code)
            dao.undo(current(), now)
            assertEquals("橙子", current().name)
            assertEquals("0082", parse().code)
            dao.restoreDefaults(now)
            assertNull(parse().code)
            dao.toggle(current(), now)
            assertEquals("0082", parse().code)
            db.parcels().clear()
            assertEquals(1, dao.active().size)
            dao.delete(current())
            assertNull(parse().code)
        } finally { db.close() }
    }

    @Test fun rescanFillsOldUnknownPlaceAndPreservesManualAndDeletedRows() {
        val db = open("refresh.db")
        try {
            val dao = db.parcels()
            val sms = File(root, "fixtures/stage5.txt").readText().trim()
            val fresh = parser.parse(sms, "test").toIncoming(sms, now, 6)!!
            val key = fresh.key!!
            assertEquals(ImportResult.NEW, dao.importOne(fresh.copy(row = fresh.row.copy(pickupLocation = null))))
            val id = dao.imported(key)!!.id
            dao.setPicked(id, true, now + 5)
            fun rescan() = runBlocking {
                val cursor = MatrixCursor(arrayOf("_id","date","address","body"))
                cursor.addRow(arrayOf<Any>(6, now, "test", sms))
                cursor.use { processInbox(it, planScan(now + 10, 7, true, null), dao, parser) {} }
            }
            assertEquals(1, rescan().filled)
            assertTrue(dao.byId(id)!!.pickupLocation == fresh.row.pickupLocation)
            assertEquals(now + 5, dao.byId(id)!!.pickedUpAt)
            assertEquals(Status.PICKED, dao.byId(id)!!.status)
            assertEquals(1, rescan().repeated)
            dao.saveManual(dao.byId(id)!!.copy(pickupLocation = null), now + 15)
            assertEquals(1, rescan().repeated)
            assertNull(dao.byId(id)!!.pickupLocation)
            dao.remove(dao.byId(id)!!)
            assertEquals(1, rescan().repeated)
            assertNull(dao.imported(key))
        } finally { db.close() }
    }

    @Test fun savedRuleRescansReviewWithoutCreatingDuplicate() {
        val db = open("rescanned.db")
        try {
            val dao = db.parcels()
            val text = "【橙子驿站】快递已到，请用货号A8-2自提。"
            val start = text.indexOf("A8-2")
            val trial = parser.tryRule(Example(text), mapOf(Field.CODE to (start until start+4)), "橙子", null, emptyList())
            assertTrue(trial.passed)
            val old = parser.parse(text).toIncoming(text, now, 7)!!
            assertEquals(ImportResult.REVIEW, dao.importOne(old))
            db.templates().save(trial.rule, null, now)
            val p = parser.withRules(db.templates().active().map { it.rule() })
            val fresh = p.parse(text).toIncoming(text, now, 7)!!
            assertEquals(ImportResult.FILLED, dao.importOne(fresh))
            val row = dao.imported(old.key!!)!!
            assertEquals("A8-2", row.pickupCode)
            assertEquals(Status.REVIEW, row.status)
            assertEquals(ImportResult.DUPLICATE, dao.importOne(fresh))
        } finally { db.close() }
    }
}
