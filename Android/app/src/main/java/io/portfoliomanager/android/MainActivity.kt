package io.portfoliomanager.android

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.LedgerRepository
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.ui.AppNavigation
import io.portfoliomanager.android.ui.MainViewModel
import io.portfoliomanager.android.ui.SafActions
import io.portfoliomanager.android.ui.theme.PortfolioManagerTheme
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import java.time.LocalDate

/**
 * 应用入口：只持有 MainViewModel；文件导入导出全部经 SAF（CreateDocument / OpenDocument）
 * 与 ContentResolver 字节流完成，不申请任何存储或网络权限。
 */
class MainActivity : ComponentActivity() {
    private lateinit var viewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm = MainViewModel(LedgerRepository(applicationContext))
        viewModel = vm
        setContent {
            val state by vm.state.collectAsState()
            PortfolioManagerTheme(themePreset = LedgerThemePreset.fromId(state.snapshot.syncMeta.themeId)) {
                PortfolioApp(viewModel = vm)
            }
        }
    }

    override fun onDestroy() {
        if (::viewModel.isInitialized) viewModel.close()
        super.onDestroy()
    }
}

private enum class PendingOpenKind { JSON_BACKUP, CSV_LEDGER, BUDGET_XLSX }

private class PendingCreate(val fileName: String, val bytes: ByteArray)

private data class JsonImportFlags(
    val clearPortfolio: Boolean = false,
    val clearLedger: Boolean = false,
)

private fun readUriBytes(context: Context, uri: Uri): ByteArray =
    context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法打开所选文件")

private fun writeUriBytes(context: Context, uri: Uri, bytes: ByteArray) {
    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法打开所选文件的写入流")
    stream.use { it.write(bytes) }
}

private fun backupFileName(): String = "PortfolioManager-backup-${LocalDate.now()}.json"

private fun transactionsCsvFileName(): String = "ledger-transactions-${LocalDate.now()}.csv"

private fun holdingsCsvFileName(): String = "securities-holdings-${LocalDate.now()}.csv"

@Composable
private fun PortfolioApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    var pendingCreate by remember { mutableStateOf<PendingCreate?>(null) }
    var pendingOpenKind by remember { mutableStateOf(PendingOpenKind.JSON_BACKUP) }
    var pendingJsonFlags by remember { mutableStateOf(JsonImportFlags()) }
    var pendingCsvAccountId by remember { mutableStateOf<Long?>(null) }
    var csvReportHandler by remember { mutableStateOf<((CsvImportReport) -> Unit)?>(null) }
    var pendingXlsxClearLedger by remember { mutableStateOf(false) }
    var xlsxReportHandler by remember { mutableStateOf<((XlsxImportReport) -> Unit)?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val pending = pendingCreate
        pendingCreate = null
        if (uri != null && pending != null) {
            runCatching { writeUriBytes(context, uri, pending.bytes) }
                .onSuccess { viewModel.postMessage("已导出：${pending.fileName}") }
                .onFailure { error -> viewModel.postError("写入文件失败：${error.message ?: "未知错误"}") }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val kind = pendingOpenKind
            val flags = pendingJsonFlags
            val accountId = pendingCsvAccountId
            val reportHandler = csvReportHandler
            val xlsxClearLedger = pendingXlsxClearLedger
            val xlsxHandler = xlsxReportHandler
            val outcome = runCatching { readUriBytes(context, uri) }
            val bytes = outcome.getOrNull()
            if (bytes == null) {
                val error = outcome.exceptionOrNull()
                viewModel.postError("读取文件失败：${error?.message ?: "未知错误"}")
            } else {
                when (kind) {
                    PendingOpenKind.JSON_BACKUP -> {
                        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                        viewModel.importBackupJson(
                            jsonText = text,
                            clearPortfolio = flags.clearPortfolio,
                            clearLedger = flags.clearLedger,
                        )
                    }
                    PendingOpenKind.CSV_LEDGER -> {
                        if (accountId == null) {
                            viewModel.postError("请先选择入账账户")
                        } else {
                            viewModel.importCsvBytes(bytes, accountId) { result ->
                                result.onSuccess { report -> reportHandler?.invoke(report) }
                            }
                        }
                    }
                    PendingOpenKind.BUDGET_XLSX -> {
                        viewModel.importBudgetXlsxBytes(bytes, clearLedger = xlsxClearLedger) { result ->
                            result.onSuccess { report -> xlsxHandler?.invoke(report) }
                        }
                    }
                }
            }
        }
    }

    fun queueCreate(fileName: String, content: String) {
        pendingCreate = PendingCreate(fileName, content.toByteArray(Charsets.UTF_8))
        createDocumentLauncher.launch(fileName)
    }

    fun queueOpen(kind: PendingOpenKind) {
        pendingOpenKind = kind
        openDocumentLauncher.launch(arrayOf("*/*"))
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
            queueOpen(PendingOpenKind.JSON_BACKUP)
        },
        importTransactionsCsv = { defaultAccountId, onReport ->
            pendingCsvAccountId = defaultAccountId
            csvReportHandler = onReport
            queueOpen(PendingOpenKind.CSV_LEDGER)
        },
        importBudgetXlsx = { clearLedger, onReport ->
            pendingXlsxClearLedger = clearLedger
            xlsxReportHandler = onReport
            queueOpen(PendingOpenKind.BUDGET_XLSX)
        },
    )

    AppNavigation(viewModel = viewModel, safActions = safActions)
}
