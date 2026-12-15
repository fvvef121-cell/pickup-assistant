package local.pickup.assistant.storage

import android.database.MatrixCursor
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import local.pickup.assistant.parsing.*
import local.pickup.assistant.sections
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
class LoadTest {
    @Test fun tenThousandMessagesRevokeResumeRepeatAndRestart() {
        val context = RuntimeEnvironment.getApplication()
        fun open() = Room.databaseBuilder(context, PickupDatabase::class.java, "load.db")
            .addCallback(PickupDatabase.initial).allowMainThreadQueries().build()
        val root = File(requireNotNull(System.getProperty("pickup.root")))
        val parser = Parser(RuleBook(File(root,"app/src/main/res/raw/pickup_rules.json").readText()))
        val plan = planScan(31 * DAY,30,true,null)
        fun input() = MatrixCursor(arrayOf("_id","date","address","body"),10000).apply {
            for (n in 1..10000) {
                val sms = when (n % 20) {
                    0 -> "【递管家】请凭取件码H6-" + n + "到松林校区" + (n % 3) + "楼人工货架取运单尾号为" + (10000 + n) + "的包裹"
                    1 -> "【美团外卖】订单即将送达取餐点，请联系骑手"
                    2 -> "【丰巢】快递已到，开柜码F-" + n + "，另一个取件码B-" + n + "。"
                    3,4,5 -> "登录验证码000000，请勿告知他人"
                    else -> "本周会议通知，场地有变动"
                }
                addRow(arrayOf<Any>(n, plan.start + n * 200000L, "106", sms))
            }
        }
        val db = open()
        try {
            val dao = db.parcels()
            fun run(limit: Int) = runBlocking {
                var scanned = 0
                input().use { c ->
                    val start = System.nanoTime()
                    val result = processInbox(c,plan,dao,parser) { if (++scanned > limit) throw SecurityException() }
                    val elapsed = (System.nanoTime()-start)/1000000
                    // Only aggregate counts and timing from generated data.
                    System.out.println("synthetic rows=" + result.inspected + " ms=" + elapsed +
                        " added=" + result.added + " review=" + result.review + " repeated=" + result.repeated)
                    result
                }
            }
            val first = run(11000)
            assertEquals(10000,first.inspected)
            assertEquals(500,first.added)
            assertEquals(500,first.review)
            assertEquals(500,first.blocked)
            assertEquals(8500,first.skipped)
            dao.resetScan()
            assertTrue(runCatching { run(2200) }.exceptionOrNull() is SecurityException)
            assertNull(dao.checkpoint())
            val second = run(11000)
            assertEquals(0,second.added + second.review + second.filled)
            assertEquals(1000,second.repeated)
            assertEquals(10000L,dao.checkpoint()?.maxId)
        } finally { db.close() }
        val reopened = open()
        try {
            val rows = runBlocking { reopened.parcels().observe().first() }
            assertEquals(1000,rows.size)
            assertEquals(3,sections(rows, Status.PENDING, "", true).size)
            assertEquals(500,sections(rows, Status.PENDING, "H6-", false).single().rows.size)
        } finally { reopened.close() }
    }
}
