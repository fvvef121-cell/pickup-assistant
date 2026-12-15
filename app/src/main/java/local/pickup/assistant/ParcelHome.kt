package local.pickup.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.withLock
import local.pickup.assistant.storage.*

private enum class Page { HOME, PARSE, ACQUIRE, EDIT, TEMPLATES, SETTINGS, BLOCKS }

@Composable
internal fun ParcelHome(access: Access, settings: (Boolean) -> Unit, refresh: () -> Unit, shared: String?,
    prefs: Options, resumeCount: Int, change: (Options) -> Unit) {
    val context = LocalContext.current.applicationContext
    val db = remember { PickupDatabase.open(context) }
    val dao = db.parcels()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    val stream = remember { dao.observe().catch { error = true } }
    val rows by stream.collectAsState(initial = null)
    var page by rememberSaveable { mutableStateOf(if (shared == null) Page.HOME else Page.TEMPLATES) }
    var seed by remember { mutableStateOf(shared?.let { local.pickup.assistant.parsing.Example(it) }) }
    var source by remember { mutableStateOf<Parcel?>(null) }
    var selected by rememberSaveable { mutableStateOf(Status.PENDING) }
    var edit by remember { mutableStateOf<Parcel?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var askDelete by remember { mutableStateOf<Parcel?>(null) }
    var askClear by remember { mutableStateOf(false) }
    var clearAll by remember { mutableStateOf(false) }
    var blockSource by remember { mutableStateOf<Parcel?>(null) }
    var showScan by rememberSaveable { mutableStateOf(false) }

    fun navigate(next: Page) {
        if (next != Page.TEMPLATES) {
            seed = null
            source = null
        }
        page = next
        feedback = ""
        showScan = false
        if (next != Page.EDIT) edit = null
    }
    fun editParcel(row: Parcel) {
        edit = row
        navigate(Page.EDIT)
    }

    fun runAction(action: suspend () -> String, success: () -> Unit = {}) {
        if (busy) return
        busy = true
        feedback = ""
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) { action() }
                success()
                feedback = message
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: SecurityException) {
                refresh()
                feedback = "短信访问被拒绝或中断。已写入的记录会保留，重新扫描可继续。"
            } catch (_: Exception) {
                feedback = "操作未完成，请重试。若扫描中断，已处理记录可安全重扫。"
            } finally { busy = false }
        }
    }

    LaunchedEffect(resumeCount, prefs.auto, access.read) {
        if (resumeCount > 0 && prefs.auto && access.read) {
            try {
                withContext(Dispatchers.IO) { scanInbox(context, dao, prefs.days, false, true) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { feedback = "未能检查最近的短信，请检查读取权限或手动扫描。" }
        }
    }
    LaunchedEffect(page, edit) { if (page == Page.EDIT && edit == null) navigate(Page.HOME) }
    val back = { navigate(if (page == Page.ACQUIRE) Page.SETTINGS else Page.HOME) }
    BackHandler(enabled = page != Page.HOME) { if (!busy) back() }
    val scan = { navigate(Page.HOME); showScan = true }
    val block: (Parcel?) -> Unit = { blockSource = it; navigate(Page.BLOCKS) }
    when {
        page == Page.TEMPLATES -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            TemplateScreen(seed, source, access.read, rows.orEmpty(), back, { block(null) }, { navigate(Page.PARSE) }, scan)
        }
        page == Page.BLOCKS -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            BlockScreen(blockSource, { navigate(if (blockSource == null) Page.TEMPLATES else Page.HOME) }, scan)
        }
        page == Page.SETTINGS -> {
            AppSettings(access, prefs, change, busy, feedback, refresh, settings, { navigate(Page.ACQUIRE) },
                { clearAll = it; askClear = true }, back)
        }
        page == Page.ACQUIRE -> TestScreen(access, settings, refresh, back)
        page == Page.PARSE -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            ParserScreen(back, { text, sender ->
                seed = local.pickup.assistant.parsing.Example(text, sender)
                navigate(Page.TEMPLATES)
            }, { analysis, text ->
                var result = ImportResult.SKIP
                runAction({
                    val incoming = analysis.toIncoming(text, System.currentTimeMillis())
                    result = if (incoming != null) dao.importOne(incoming) else ImportResult.SKIP
                    result.label
                }) {
                    selected = if (result == ImportResult.REVIEW) Status.REVIEW else Status.PENDING
                    navigate(Page.HOME)
                }
            }, busy, feedback)
        }
        page == Page.EDIT && edit != null -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            ParcelEditor(edit!!, busy, feedback, back) { row ->
                runAction({
                    dao.saveManual(row, System.currentTimeMillis())
                    "包裹已保存"
                }) {
                    selected = if (row.status == Status.PICKED) Status.PICKED else Status.PENDING
                    navigate(Page.HOME)
                }
            }
        }
        else -> ParcelList(
            rows, selected, error, busy, feedback, showScan, access.read, prefs.days, { change(prefs.copy(days = it)) },
            onSelect = { selected = it; feedback = "" },
            onAdd = { editParcel(Parcel(receivedAt = System.currentTimeMillis())) },
            onParse = { navigate(Page.PARSE) },
            onSettings = { navigate(Page.SETTINGS) },
            block = block,
            batch = { chosen ->
                runAction({
                    dao.pickMany(chosen, System.currentTimeMillis())
                    "已领取 " + chosen.size + " 件，可在已领取中撤销"
                })
            },
            templates = { source = it; navigate(Page.TEMPLATES) },
            toggleScan = { showScan = !showScan; feedback = "" },
            onScan = { days, full ->
                runAction({
                    scanInbox(context, dao, days, full).summary()
                }) { selected = Status.PENDING }
            },
            refresh = refresh, settings = { settings(false) },
            onEdit = ::editParcel, onDelete = { askDelete = it },
            onToggle = { row ->
                val picked = row.status == Status.PENDING
                runAction({
                    dao.setPicked(row.id, picked, System.currentTimeMillis())
                    if (picked) "已移至「已领取」，可在那里撤销" else "已恢复到待领取"
                })
            }
        )
    }

    if (askClear || askDelete != null) {
        val target = askDelete
        val wipe = askClear && clearAll
        val dismiss = { askClear = false; askDelete = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (wipe) "清除全部本地数据？" else if (target == null) "清空全部包裹数据？" else "删除这条记录？") },
            text = {
                Text(if (wipe) "永久删除全部包裹、扫描记录、自定义模板和设置，重置屏蔽规则并关闭自动添加取件码。此操作不可撤销，不会修改系统短信。"
                else if (target == null)
                    "将永久清除全部包裹、导入标记和扫描进度，并关闭自动添加取件码。不会删除系统短信，之后可重新扫描导入。"
                else "删除无法撤销。系统短信不受影响。保留该短信的去重标记，避免重扫后再次出现。")
            },
            confirmButton = {
                TextButton(onClick = {
                    dismiss()
                    if (target == null) change(if (wipe) Options() else prefs.copy(auto = false))
                    runAction({
                        scanLock.withLock {
                            if (wipe) db.runInTransaction {
                                dao.clear()
                                db.templates().clear()
                                db.blocks().reset()
                            } else if (target == null) dao.clear() else check(dao.remove(target) == 1)
                        }
                        if (wipe) "已清除本地数据并恢复默认设置" else if (target == null) "已清空包裹，自动添加取件码已关闭" else "已删除记录"
                    })
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }
        )
    }
}
