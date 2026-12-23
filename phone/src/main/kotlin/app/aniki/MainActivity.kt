package app.aniki

import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as Picture
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aniki.engine.Side
import app.aniki.record.Board
import app.aniki.record.BackupFolder
import app.aniki.record.Need
import app.aniki.record.PauseTile
import app.aniki.record.PhoneNeed
import app.aniki.record.ownPage
import app.aniki.record.sources.Health
import app.aniki.ui.Actions
import app.aniki.ui.AskBar
import app.aniki.ui.AnikiTheme
import app.aniki.ui.ChecksScreen
import app.aniki.ui.LocalSide
import app.aniki.ui.LockedScreen
import app.aniki.ui.MainModel
import app.aniki.ui.Page
import app.aniki.ui.NowScreen
import app.aniki.ui.Numbers
import app.aniki.ui.PageOf
import app.aniki.ui.PortraitScreen
import app.aniki.ui.ReadsScreen
import app.aniki.ui.RecorderScreen
import app.aniki.ui.SideBar
import app.aniki.ui.SourcesScreen
import app.aniki.ui.TimelineScreen
import kotlinx.coroutines.delay

/** A folder on the phone itself. Folders of online services aren't offered, and [BackupFolder] refuses them as well. */
private class LocalFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?) = super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class LocalFile : ActivityResultContracts.CreateDocument(BackupFolder.PLAIN) {
    override fun createIntent(context: Context, input: String) = super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class LocalText : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>) = super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private fun onPhone(path: String): Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")

class MainActivity : ComponentActivity() {
    private val model by viewModels<MainModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val open by gate.open.collectAsState()
            AnikiTheme { if (open) Screens() else LockedScreen { gate.ask(this) } }
        }
        if (savedInstanceState == null) handed(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handed(intent)
    }

    /** Files that the owner has shared with Aniki or opened with it. Nothing of them is stored before they say so. */
    private fun handed(intent: Intent) {
        model.hand(
            when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                Intent.ACTION_VIEW -> listOfNotNull(intent.data)
                else -> return
            },
        )
    }

    private val gate get() = (application as Aniki).gate

    override fun onStart() {
        super.onStart()
        gate.comes { gate.ask(this) }
        // No picture of the screens among the apps used last, where anybody could see it.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!model.guarded.value)
    }

    override fun onStop() {
        gate.goes()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        model.wake()
    }

    @Composable
    private fun Screens() {
        // Before the first day has been worked out there is nothing to look at but the recorder and what it asks for.
        var tab by rememberSaveable { mutableIntStateOf(if (model.told) NOW else RECORDER) }
        var part by rememberSaveable { mutableIntStateOf(OVERVIEW) }
        val side by model.side.collectAsState()
        val parted by model.parted.collectAsState()
        var pages by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val board by model.board.collectAsState()
        val numbers by model.numbers.collectAsState()
        val checks by model.checks.collectAsState()
        val said by model.said.collectAsState()
        val guarded by model.guarded.collectAsState()
        val snackbar = remember { SnackbarHostState() }
        val owner = LocalLifecycleOwner.current

        val several = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.wake() }
        val health = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { model.healthAllowed(it.size) }
        val folder = rememberLauncherForActivityResult(remember { LocalFolder() }) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                model.useFolder(uri)
            }
        }
        val exports = rememberLauncherForActivityResult(remember { LocalFolder() }) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                model.useExports(uri)
            }
        }
        val file = rememberLauncherForActivityResult(remember { LocalText() }) { uri -> if (uri != null) pages = pages + Page.add("$uri") }
        val handed by model.handed.collectAsState()
        LaunchedEffect(handed) {
            if (handed.isNotEmpty()) {
                pages = pages + handed.reversed().map { Page.add("$it") }
                model.handed.value = emptyList()
            }
        }
        val copy = rememberLauncherForActivityResult(remember { LocalFile() }) { uri: Uri? ->
            if (uri != null) model.wholeCopy(uri)
        }

        LaunchedEffect(tab, part) {
            val checking = tab == RECORDER && part == CHECKS
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    model.refresh()
                    if (checking) model.loadChecks()
                    delay(if (checking) 30_000 else 5_000)
                }
            }
        }
        LaunchedEffect(said) {
            said?.let {
                snackbar.showSnackbar(it)
                model.heard()
            }
        }

        val actions = remember {
            Actions(
                allow = { need ->
                    when {
                        need == PhoneNeed.HEALTH -> health.launch(Health.permissions)
                        // Samsung Health has only one place for its exports, so the picker opens there.
                        need == PhoneNeed.EXPORT -> exports.launch(onPhone("Download/Samsung Health"))
                        need.permissions.isEmpty() || turnedDown(need) -> {
                            model.ask(need)
                            open(need.page(this))
                        }
                        else -> {
                            model.ask(need)
                            several.launch(need.permissions.toTypedArray())
                        }
                    }
                },
                pause = model::pause,
                go = model::go,
                roundNow = model::roundNow,
                turn = model::turn,
                isOn = model::isOn,
                change = { need -> if (need == PhoneNeed.EXPORT) exports.launch(onPhone("Download/Samsung Health")) else open(need.page(this)) },
                open = { pages = pages + it },
                back = { pages = pages.dropLast(1) },
                home = { pages = emptyList() },
                copied = model::copied,
                share = ::share,
                pickFolder = { folder.launch(onPhone("Documents")) },
                pickFile = { file.launch(arrayOf("*/*")) },
                wholeCopy = { copy.launch("aniki-full.db.gz.age") },
                locked = {
                    pages = pages.dropLast(1)
                    if (!model.hasFolder()) folder.launch(onPhone("Documents"))
                },
                removeOpen = model::removeOpen,
                again = ::again,
                guard = model::guard,
                tile = if (Build.VERSION.SDK_INT >= 33) ::offerTile else null,
                nameOf = model::sourceName,
            )
        }

        BackHandler(pages.isNotEmpty()) { pages = pages.dropLast(1) }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    listOf("Now" to R.drawable.ic_now, "Timeline" to R.drawable.ic_timeline, "Portrait" to R.drawable.ic_portrait, "Recorder" to R.drawable.ic_eye).forEachIndexed { i, (name, icon) ->
                        val go = {
                            // A second tap goes back to where the tab begins.
                            if (tab == i && pages.isEmpty()) part = OVERVIEW
                            tab = i
                            pages = emptyList()
                        }
                        NavigationBarItem(selected = tab == i, onClick = go, icon = {
                            val calls = i == RECORDER && calls(board, numbers)
                            BadgedBox({ if (calls) Badge() }) { Icon(painterResource(icon), if (calls) "Something to look at" else null) }
                        }, label = { Text(name) })
                    }
                }
            },
        ) { all ->
            val page = pages.lastOrNull()
            val chips: (@Composable () -> Unit)? = when {
                page == null && tab == RECORDER -> { { Parts(part) { part = it } } }
                // Pages of the recorder tell of the ledger, and there is only one.
                parted && (if (page == null) tab != RECORDER else Page.isWorkedOut(page)) -> { { SideBar(side, model::turn) } }
                else -> null
            }
            Under(chips, all) { inset ->
                CompositionLocalProvider(LocalSide provides if (parted) side else Side.WITH) {
                    when {
                        page != null -> PageOf(page, board, model, actions, inset)
                        tab == NOW -> NowScreen(model, actions, inset)
                        tab == TIMELINE -> TimelineScreen(model, actions, inset)
                        tab == PORTRAIT -> PortraitScreen(model, actions, inset)
                        part == READS -> ReadsScreen(model, actions, inset)
                        part == SOURCES -> SourcesScreen(board, actions, inset)
                        part == CHECKS -> ChecksScreen(checks, numbers, guarded, actions, inset)
                        else -> RecorderScreen(board, numbers, actions, inset) { AskBar(model, actions) }
                    }
                }
            }
        }
    }

    /** Whether the recorder has something to say that shouldn't wait until somebody looks there. */
    private fun calls(board: Board, numbers: Numbers) = board.troubles.isNotEmpty() || numbers.backupTrouble != null || numbers.backupFolder && !numbers.backupLocked

    /** Something that stays above the page while it scrolls. */
    @Composable
    private fun Under(chips: (@Composable () -> Unit)?, inset: PaddingValues, content: @Composable (PaddingValues) -> Unit) {
        val top = PaddingValues(top = inset.calculateTopPadding())
        // The page keeps its place in the tree, or it would forget how far it was scrolled when the chips come and go.
        Column {
            if (chips != null) Box(Modifier.padding(top).consumeWindowInsets(top).padding(top = 8.dp)) { chips() }
            content(if (chips == null) inset else PaddingValues(bottom = inset.calculateBottomPadding()))
        }
    }

    /** What the recorder does and what it has read. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Parts(part: Int, go: (Int) -> Unit) = FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Overview", "Reads", "Sources", "Checks").forEachIndexed { i, name -> FilterChip(selected = part == i, onClick = { go(i) }, label = { Text(name) }) }
    }

    /** Android shows a permission dialog only so often; after that, only the settings page helps. */
    private fun turnedDown(need: Need): Boolean = model.asked(need) && need.permissions.none { shouldShowRequestPermissionRationale(it) }

    private fun open(page: Intent) {
        try {
            startActivity(page)
        } catch (e: ActivityNotFoundException) {
            startActivity(ownPage())
        }
    }

    /** The ledger is open everywhere in the app, so another one can only come in with a new start. */
    private fun again() {
        startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }

    private fun share(report: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Aniki test report").putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, "Share the report"))
    }

    /** Android asks its owner whether the tile may go into the quick settings. */
    private fun offerTile(which: Class<*>) {
        if (Build.VERSION.SDK_INT < 33) return
        val pause = which == PauseTile::class.java
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, which), getString(if (pause) R.string.app_name else R.string.mark), Picture.createWithResource(this, if (pause) R.drawable.ic_eye else R.drawable.ic_mark), mainExecutor,
        ) { answer -> if (answer == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) model.say("The tile is there already.") }
    }

    private companion object {
        const val NOW = 0
        const val TIMELINE = 1
        const val PORTRAIT = 2
        const val RECORDER = 3

        // Within the recorder.
        const val OVERVIEW = 0
        const val READS = 1
        const val SOURCES = 2
        const val CHECKS = 3
    }
}
