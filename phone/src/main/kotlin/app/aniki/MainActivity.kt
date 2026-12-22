package app.aniki

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aniki.record.Need
import app.aniki.record.PhoneNeed
import app.aniki.record.ownPage
import app.aniki.record.sources.Health
import app.aniki.ui.Actions
import app.aniki.ui.AnikiTheme
import app.aniki.ui.ChecksScreen
import app.aniki.ui.MainModel
import app.aniki.ui.RecorderScreen
import app.aniki.ui.SourcesScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model by viewModels<MainModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AnikiTheme { Screens() } }
    }

    override fun onResume() {
        super.onResume()
        model.wake()
    }

    @Composable
    private fun Screens() {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val board by model.board.collectAsState()
        val numbers by model.numbers.collectAsState()
        val checks by model.checks.collectAsState()
        val said by model.said.collectAsState()
        val snackbar = remember { SnackbarHostState() }
        val owner = LocalLifecycleOwner.current

        val several = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.wake() }
        val health = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { model.healthAllowed(it.size) }
        val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                model.useFolder(uri)
            }
        }
        val exports = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                model.useExports(uri)
            }
        }
        val copy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri: Uri? ->
            if (uri != null) model.wholeCopy(uri)
        }

        LaunchedEffect(tab) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    model.refresh()
                    if (tab == 2) model.loadChecks()
                    delay(if (tab == 2) 30_000 else 5_000)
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
                        need == PhoneNeed.EXPORT -> exports.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/Samsung Health"))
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
                share = ::share,
                pickFolder = { folder.launch(null) },
                wholeCopy = { copy.launch("aniki-full.db.gz") },
                nameOf = model::sourceName,
            )
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    listOf("Recorder" to R.drawable.ic_eye, "Sources" to R.drawable.ic_sources, "Checks" to R.drawable.ic_checks).forEachIndexed { i, (name, icon) ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(painterResource(icon), null) }, label = { Text(name) })
                    }
                }
            },
        ) { inset ->
            when (tab) {
                0 -> RecorderScreen(board, numbers, actions, inset)
                1 -> SourcesScreen(board, actions, inset)
                else -> ChecksScreen(checks, numbers, actions, inset)
            }
        }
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

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Aniki test report").putExtra(Intent.EXTRA_TEXT, model.report())
        startActivity(Intent.createChooser(send, "Share the report"))
    }
}
