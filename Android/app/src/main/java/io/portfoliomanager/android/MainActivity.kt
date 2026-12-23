package io.portfoliomanager.android

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowCompat
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.ImportFileKind
import io.portfoliomanager.android.data.IncomingImportFile
import io.portfoliomanager.android.data.LedgerRepository
import io.portfoliomanager.android.data.StoragePermissionHelper
import io.portfoliomanager.android.data.UpdateCache
import io.portfoliomanager.android.data.UpdateChecker
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.data.detectImportKind
import io.portfoliomanager.android.data.extractIncomingUri
import io.portfoliomanager.android.data.readUriBytesRobust
import io.portfoliomanager.android.data.writeUriBytesRobust
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.ui.AppNavigation
import io.portfoliomanager.android.ui.MainViewModel
import io.portfoliomanager.android.ui.SafActions
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import io.portfoliomanager.android.ui.theme.PortfolioManagerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 应用入口：只持有 MainViewModel；文件读取与写入全部在后台单线程 IO 执行器完成。
 * 系统选择器（ACTION_GET_CONTENT / ACTION_OPEN_DOCUMENT）与外部 ACTION_VIEW / ACTION_SEND 都经
 * readUriBytesRobust 多级回退读取；仅声明最小 INTERNET 权限用于按需拉取公开行情与汇率。
 */
class MainActivity : ComponentActivity() {
    private lateinit var viewModel: MainViewModel
    private val incomingImportFiles = MutableStateFlow<IncomingImportFile?>(null)
    private val documentIoExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "portfolio-document-io").apply { isDaemon = true }
    }
    private var incomingReadGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        val vm = MainViewModel(
            repository = LedgerRepository(applicationContext),
            updateChecker = UpdateChecker(),
            updateCache = UpdateCache(applicationContext),
        )
        viewModel = vm
        setContent {
            val isDark = isSystemInDarkTheme()
            // 根部只收集 themeId 与 uiDensity；搜索/提示等高频状态只在 AppNavigation 内部收集一次。
            val themeId by remember(vm) {
                vm.state.map { it.snapshot.syncMeta.themeId }.distinctUntilChanged()
            }.collectAsState(initial = vm.state.value.snapshot.syncMeta.themeId)
            val uiDensityId by remember(vm) {
                vm.state.map { it.snapshot.syncMeta.uiDensity }.distinctUntilChanged()
            }.collectAsState(initial = vm.state.value.snapshot.syncMeta.uiDensity)
            val incomingFile by incomingImportFiles.collectAsState()
            LaunchedEffect(isDark) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
            }
            PortfolioManagerTheme(
                themePreset = LedgerThemePreset.fromId(themeId),
                uiDensity = UiDensity.fromId(uiDensityId),
                darkTheme = isDark,
            ) {
                PortfolioApp(
                    viewModel = vm,
                    incomingImportFile = incomingFile,
                    onIncomingImportFile = { file -> incomingImportFiles.value = file },
                    onIncomingImportConsumed = { incomingImportFiles.value = null },
                    ioExecutor = documentIoExecutor,
                )
            }
        }
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onDestroy() {
        documentIoExecutor.shutdownNow()
        if (::viewModel.isInitialized) viewModel.close()
        super.onDestroy()
    }

    /** 外部「用其他应用打开 / 分享」入口：立刻在 IO 线程读取，完成后清理 intent 防止重建重复弹出。 */
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_SEND) return
        val uri = extractIncomingUri(intent) ?: return
        val generation = ++incomingReadGeneration
        documentIoExecutor.execute {
            val outcome = runCatching { readUriBytesRobust(applicationContext, uri) }
            runOnUiThread {
                if (isDestroyed || generation != incomingReadGeneration) return@runOnUiThread
                clearHandledIntent(intent)
                outcome.onSuccess { (fileName, bytes) ->
                    incomingImportFiles.value = IncomingImportFile(
                        fileName = fileName,
                        bytes = bytes,
                        detectedKind = detectImportKind(fileName, bytes),
                    )
                }.onFailure { error ->
                    viewModel.postError("读取外部文件失败：${error.message ?: "未知错误"}")
                }
            }
        }
    }

    private fun clearHandledIntent(intent: Intent) {
        setIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
        intent.action = null
        intent.data = null
        intent.removeExtra(Intent.EXTRA_STREAM)
        intent.clipData = null
    }
}

private class PendingCreate(val fileName: String, val bytes: ByteArray)

private data class JsonImportFlags(
    val clearPortfolio: Boolean = false,
    val clearLedger: Boolean = false,
)

/** 国产机主选择器：ACTION_GET_CONTENT + CATEGORY_OPENABLE + 通配类型，经系统 chooser 展示。 */
private class GetContentWithChooserContract : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent {
        val inner = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(inner, "选择要导入的文件")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode != Activity.RESULT_OK || intent == null) {
            null
        } else {
            intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }
}

private fun backupFileName(): String = "PortfolioManager-backup-${LocalDate.now()}.json"

private fun transactionsCsvFileName(): String = "ledger-transactions-${LocalDate.now()}.csv"

private fun holdingsCsvFileName(): String = "securities-holdings-${LocalDate.now()}.csv"

@Composable
private fun PortfolioApp(
    viewModel: MainViewModel,
    incomingImportFile: IncomingImportFile?,
    onIncomingImportFile: (IncomingImportFile) -> Unit,
    onIncomingImportConsumed: () -> Unit,
    ioExecutor: ExecutorService,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var pendingCreate by remember { mutableStateOf<PendingCreate?>(null) }
    var pendingOpenKind by remember { mutableStateOf<ImportFileKind?>(null) }
    var pendingJsonFlags by remember { mutableStateOf(JsonImportFlags()) }
    var pendingCsvAccountId by remember { mutableStateOf<Long?>(null) }
    var csvReportHandler by remember { mutableStateOf<((CsvImportReport) -> Unit)?>(null) }
    var pendingXlsxClearLedger by remember { mutableStateOf(false) }
    var xlsxReportHandler by remember { mutableStateOf<((XlsxImportReport) -> Unit)?>(null) }

    var hasFileAccessPermission by remember {
        mutableStateOf(StoragePermissionHelper.hasFullFileAccess(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasFileAccessPermission = StoragePermissionHelper.hasFullFileAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasFileAccessPermission = granted || StoragePermissionHelper.hasFullFileAccess(context)
    }

    fun clearPendingOpen() {
        pendingOpenKind = null
        pendingJsonFlags = JsonImportFlags()
        pendingCsvAccountId = null
        csvReportHandler = null
        pendingXlsxClearLedger = false
        xlsxReportHandler = null
    }

    fun handlePickedUri(uri: Uri?) {
        val requestedKind = pendingOpenKind
        val flags = pendingJsonFlags
        val accountId = pendingCsvAccountId
        val reportHandler = csvReportHandler
        val xlsxClearLedger = pendingXlsxClearLedger
        val xlsxHandler = xlsxReportHandler
        clearPendingOpen()
        if (uri == null) return
        ioExecutor.execute {
            val outcome = runCatching {
                readUriBytesRobust(context.applicationContext, uri)
            }
            mainHandler.post {
                outcome.onFailure { error ->
                    viewModel.postError("读取文件失败：${error.message ?: "未知错误"}")
                }
                outcome.onSuccess { (fileName, bytes) ->
                    when (requestedKind) {
                        null -> onIncomingImportFile(
                            IncomingImportFile(
                                fileName = fileName,
                                bytes = bytes,
                                detectedKind = detectImportKind(fileName, bytes),
                            ),
                        )
                        ImportFileKind.JSON_BACKUP -> {
                            viewModel.importBackupJson(
                                jsonText = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"),
                                clearPortfolio = flags.clearPortfolio,
                                clearLedger = flags.clearLedger,
                            )
                        }
                        ImportFileKind.CSV_LEDGER -> {
                            if (accountId == null) {
                                viewModel.postError("请先选择入账账户")
                            } else {
                                viewModel.importCsvBytes(bytes, accountId) { result ->
                                    result.onSuccess { report -> reportHandler?.invoke(report) }
                                }
                            }
                        }
                        ImportFileKind.BUDGET_XLSX -> {
                            viewModel.importBudgetXlsxBytes(bytes, clearLedger = xlsxClearLedger) { result ->
                                result.onSuccess { report -> xlsxHandler?.invoke(report) }
                            }
                        }
                    }
                }
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val pending = pendingCreate
        pendingCreate = null
        if (uri != null && pending != null) {
            ioExecutor.execute {
                val outcome = runCatching {
                    writeUriBytesRobust(context.applicationContext, uri, pending.bytes)
                }
                mainHandler.post {
                    outcome.onSuccess { viewModel.postMessage("已导出：${pending.fileName}") }
                        .onFailure { error ->
                            viewModel.postError("写入文件失败：${error.message ?: "未知错误"}")
                        }
                }
            }
        }
    }

    val getContentLauncher = rememberLauncherForActivityResult(
        contract = GetContentWithChooserContract(),
    ) { uri -> handlePickedUri(uri) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> handlePickedUri(uri) }

    fun launchSystemDocumentPicker() {
        try {
            openDocumentLauncher.launch(arrayOf("*/*"))
        } catch (error: ActivityNotFoundException) {
            viewModel.postError("无法打开系统文件选择器：未找到可用的系统文件管理应用")
        } catch (error: Exception) {
            viewModel.postError("无法打开系统文件选择器：${error.message ?: "未知错误"}")
        }
    }

    fun launchPreferredPicker() {
        try {
            getContentLauncher.launch(Unit)
        } catch (error: ActivityNotFoundException) {
            launchSystemDocumentPicker()
        } catch (error: Exception) {
            viewModel.postError("无法打开文件选择器：${error.message ?: "未知错误"}")
        }
    }

    fun requestFileAccessPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(StoragePermissionHelper.buildAllFilesAccessIntent(context))
            } catch (error: Exception) {
                viewModel.postError("无法打开本机文件访问权限设置：${error.message ?: "未知错误"}")
            }
        } else {
            try {
                requestStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            } catch (error: Exception) {
                viewModel.postError("无法申请本机文件读取权限：${error.message ?: "未知错误"}")
            }
        }
    }

    fun queueCreate(fileName: String, content: String) {
        pendingCreate = PendingCreate(fileName, content.toByteArray(Charsets.UTF_8))
        createDocumentLauncher.launch(fileName)
    }

    fun queueOpen(kind: ImportFileKind) {
        pendingOpenKind = kind
        launchPreferredPicker()
    }

    val safActions = SafActions(
        exportBackupJson = {
            viewModel.exportBackupJson { result ->
                result.onSuccess { content -> queueCreate(backupFileName(), content) }
            }
        },
        exportTransactionsCsv = {
            viewModel.exportTransactionsCsv { result ->
                result.onSuccess { content -> queueCreate(transactionsCsvFileName(), content) }
            }
        },
        exportHoldingsCsv = {
            viewModel.exportHoldingsCsv { result ->
                result.onSuccess { content -> queueCreate(holdingsCsvFileName(), content) }
            }
        },
        importBackupJson = { clearPortfolio, clearLedger ->
            pendingJsonFlags = JsonImportFlags(clearPortfolio = clearPortfolio, clearLedger = clearLedger)
            queueOpen(ImportFileKind.JSON_BACKUP)
        },
        importTransactionsCsv = { defaultAccountId, onReport ->
            pendingCsvAccountId = defaultAccountId
            csvReportHandler = onReport
            queueOpen(ImportFileKind.CSV_LEDGER)
        },
        importBudgetXlsx = { clearLedger, onReport ->
            pendingXlsxClearLedger = clearLedger
            xlsxReportHandler = onReport
            queueOpen(ImportFileKind.BUDGET_XLSX)
        },
        hasFileAccessPermission = hasFileAccessPermission,
        requestFileAccessPermission = { requestFileAccessPermission() },
        openWithSystemPicker = {
            clearPendingOpen()
            launchSystemDocumentPicker()
        },
    )

    AppNavigation(
        viewModel = viewModel,
        safActions = safActions,
        incomingImportFile = incomingImportFile,
        onIncomingImportConsumed = onIncomingImportConsumed,
    )
}
