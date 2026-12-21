package io.portfoliomanager.android.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.min

/** 可导入的文件类型：证券/账本完整 JSON、账单 CSV、iOS 记账本 Budget.xlsx。 */
enum class ImportFileKind { JSON_BACKUP, CSV_LEDGER, BUDGET_XLSX }

/** 外部 ACTION_VIEW / ACTION_SEND 读入内存后的待确认导入文件。 */
data class IncomingImportFile(
    val fileName: String,
    val bytes: ByteArray,
    val detectedKind: ImportFileKind?,
)

private const val DEFAULT_IMPORT_FILE_NAME = "导入文件"
private const val MAX_SNIFF_BYTES = 64 * 1024
private const val READ_GUIDANCE =
    "请开启本机文件读取权限，或从文件管理 / 微信点击「分享 → 投资组合管家」重新导入。"

private val CSV_WALLET_MARKERS = listOf("微信支付账单明细", "支付宝交易记录明细查询")
private val CSV_HEADER_HINTS = listOf(
    "交易时间", "交易分类", "收/支", "收支", "金额", "日期", "类型", "分类", "账户", "备注", "UUID",
)

/**
 * 纯函数：优先按 ZIP magic / JSON 形态 / 逗号分隔文本判断；内容无法判断时按扩展名回退。
 * ZIP magic 与 .xlsx 扩展名都视为 BUDGET_XLSX；JSON 需在 BOM 与前导空白之后以 { 开头。
 */
fun detectImportKind(fileName: String?, bytes: ByteArray): ImportFileKind? {
    val extension = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
    if (hasZipMagic(bytes) || extension == "xlsx") return ImportFileKind.BUDGET_XLSX

    val start = firstNonWhitespaceAfterUtf8Bom(bytes)
    if (start >= 0 && bytes[start] == '{'.code.toByte()) {
        val hasQuote = (start until bytes.size).any { bytes[it] == '"'.code.toByte() }
        val endsWithBrace = lastNonWhitespaceByte(bytes) == '}'.code.toByte()
        if (extension == "json" || hasQuote || endsWithBrace) return ImportFileKind.JSON_BACKUP
    }

    if (extension == "csv") return ImportFileKind.CSV_LEDGER
    if (looksLikeCsvBytes(bytes)) return ImportFileKind.CSV_LEDGER
    if (extension == "json") return ImportFileKind.JSON_BACKUP
    return null
}

/** 精准 MIME + 国产机兼容项（text/plain、octet-stream、通配 MIME），避免选择器置灰。 */
fun mimeTypesFor(kind: ImportFileKind): Array<String> = when (kind) {
    ImportFileKind.JSON_BACKUP -> arrayOf(
        "application/json",
        "text/json",
        "text/plain",
        "application/octet-stream",
        "*/*",
    )
    ImportFileKind.CSV_LEDGER -> arrayOf(
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/plain",
        "application/vnd.ms-excel",
        "application/octet-stream",
        "*/*",
    )
    ImportFileKind.BUDGET_XLSX -> arrayOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-excel",
        "application/zip",
        "application/octet-stream",
        "*/*",
    )
}

private fun hasZipMagic(bytes: ByteArray): Boolean =
    bytes.size >= 4 &&
        bytes[0] == 0x50.toByte() &&
        bytes[1] == 0x4B.toByte() &&
        bytes[2] == 0x03.toByte() &&
        bytes[3] == 0x04.toByte()

private fun isAsciiWhitespace(byte: Byte): Boolean = when (byte.toInt()) {
    0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20 -> true
    else -> false
}

private fun firstNonWhitespaceAfterUtf8Bom(bytes: ByteArray): Int {
    var index = 0
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        index = 3
    }
    while (index < bytes.size && isAsciiWhitespace(bytes[index])) index++
    return if (index < bytes.size) index else -1
}

private fun lastNonWhitespaceByte(bytes: ByteArray): Byte? {
    var index = bytes.lastIndex
    while (index >= 0 && isAsciiWhitespace(bytes[index])) index--
    return if (index >= 0) bytes[index] else null
}

private fun looksLikeCsvBytes(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false
    val text = decodeTextProbe(bytes) ?: return false
    if (!isPlausibleText(text)) return false
    val lines = text.removePrefix("\uFEFF").lineSequence()
        .map { it.trim().trim('\uFEFF') }
        .filter { it.isNotEmpty() }
        .take(40)
        .toList()
    if (lines.isEmpty()) return false
    val first = lines.first()
    if (first.contains(',') && hasAtLeastTwoFields(first)) return true
    if (CSV_WALLET_MARKERS.any { text.contains(it) }) return true
    return lines.any { line -> line.contains(',') && CSV_HEADER_HINTS.any { line.contains(it) } }
}

private fun hasAtLeastTwoFields(line: String): Boolean =
    line.split(',').count { it.trim().isNotEmpty() } >= 2

private fun decodeTextProbe(bytes: ByteArray): String? {
    val length = min(bytes.size, MAX_SNIFF_BYTES)
    return decodeStrictWithTailTrim(bytes, length, Charsets.UTF_8)
        ?: decodeStrictWithTailTrim(bytes, length, Charset.forName("GB18030"))
}

private fun decodeStrictWithTailTrim(bytes: ByteArray, length: Int, charset: Charset): String? {
    val maxTrim = min(3, length)
    for (trim in 0..maxTrim) {
        val size = length - trim
        if (size <= 0) continue
        val decoded = decodeStrict(bytes, size, charset)
        if (decoded != null) return decoded
    }
    return null
}

private fun decodeStrict(bytes: ByteArray, length: Int, charset: Charset): String? = try {
    charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes, 0, length))
        .toString()
} catch (_: CharacterCodingException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private fun isPlausibleText(text: String): Boolean {
    if (text.isBlank()) return false
    for (ch in text) {
        if (ch == '\uFFFD' || ch == '\u0000' || ch.code == 0x7F) return false
        if (ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') return false
    }
    return true
}

private class DocumentTooLargeException(message: String) : IOException(message)

/**
 * 读取 URI 字节：file:// 直接读本地文件；content:// 依次尝试 openInputStream、
 * openAssetFileDescriptor、openFileDescriptor。必须在后台线程调用。
 */
fun readUriBytesRobust(
    context: Context,
    uri: Uri,
    maxBytes: Int = 128 * 1024 * 1024,
): Pair<String, ByteArray> {
    require(maxBytes > 0) { "maxBytes 必须大于 0" }
    val fileName = resolveDisplayName(context, uri)
    if (uri.scheme.equals("file", ignoreCase = true)) {
        val file = uri.path?.takeIf { it.isNotBlank() }?.let(::File)
            ?: throw SecurityException("无法读取本机文件。$READ_GUIDANCE")
        if (!file.canRead()) {
            throw SecurityException("无法读取本机文件。$READ_GUIDANCE")
        }
        try {
            if (file.length() > maxBytes) {
                throw DocumentTooLargeException("文件过大，超过读取上限（${formatByteSize(maxBytes.toLong())}）")
            }
            val bytes = file.inputStream().use { readLimited(it, maxBytes) }
            return fileName to bytes
        } catch (error: DocumentTooLargeException) {
            throw error
        } catch (error: SecurityException) {
            throw SecurityException("无法读取本机文件。$READ_GUIDANCE", error)
        } catch (error: Exception) {
            throw IOException("无法读取本机文件。$READ_GUIDANCE（${error.message ?: "未知错误"}）", error)
        }
    }

    val resolver = context.contentResolver
    if (uri.scheme.equals("content", ignoreCase = true)) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    var lastError: Throwable? = null
    fun attempt(open: () -> InputStream?): ByteArray? {
        try {
            val stream = open() ?: return null
            return stream.use { readLimited(it, maxBytes) }
        } catch (error: DocumentTooLargeException) {
            throw error
        } catch (error: Exception) {
            lastError = error
            return null
        }
    }

    val bytes = attempt { resolver.openInputStream(uri) }
        ?: attempt { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }
        ?: attempt {
            resolver.openFileDescriptor(uri, "r")?.let { pfd -> ParcelFileDescriptor.AutoCloseInputStream(pfd) }
        }
    if (bytes != null) return fileName to bytes

    val causeChain = generateSequence(lastError) { it.cause }
    val securityDenied = causeChain.any { it is SecurityException }
    val detail = when {
        securityDenied -> "系统拒绝了该文件的读取权限"
        lastError != null -> lastError?.message?.takeIf { it.isNotBlank() }
            ?: lastError?.javaClass?.simpleName
            ?: "未知错误"
        else -> "文件选择器没有返回可读取的数据"
    }
    throw IOException("无法读取文件（$detail）。$READ_GUIDANCE", lastError)
}

private fun resolveDisplayName(context: Context, uri: Uri): String {
    val providerName = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index < 0) null else cursor.getString(index)?.takeIf { it.isNotBlank() }
            }
    }.getOrNull()
    return providerName
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: DEFAULT_IMPORT_FILE_NAME
}

private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) {
            throw DocumentTooLargeException("文件过大，超过读取上限（${formatByteSize(maxBytes.toLong())}）")
        }
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

private fun formatByteSize(size: Long): String = when {
    size >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", size / (1024.0 * 1024.0 * 1024.0))
    size >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0))
    size >= 1024L -> String.format(Locale.US, "%.1f KB", size / 1024.0)
    else -> "$size B"
}

/** 依次尝试文本截断 / 覆盖写、AFD 与 PFD 写入流。必须在后台线程调用。 */
fun writeUriBytesRobust(context: Context, uri: Uri, bytes: ByteArray) {
    val resolver = context.contentResolver
    val attempts: List<() -> OutputStream?> = listOf(
        { resolver.openOutputStream(uri, "wt") },
        { resolver.openOutputStream(uri, "w") },
        { resolver.openAssetFileDescriptor(uri, "w")?.createOutputStream() },
        { resolver.openFileDescriptor(uri, "w")?.let { pfd -> ParcelFileDescriptor.AutoCloseOutputStream(pfd) } },
    )
    var lastError: Throwable? = null
    for (open in attempts) {
        try {
            val stream = open() ?: continue
            stream.use { output ->
                output.write(bytes)
                output.flush()
            }
            return
        } catch (error: Exception) {
            lastError = error
        }
    }
    val reason = lastError?.message?.takeIf { it.isNotBlank() } ?: lastError?.javaClass?.simpleName
    throw IOException(
        if (reason != null) "无法写入所选文件：$reason" else "无法写入所选文件：系统没有返回可写入的文件流",
        lastError,
    )
}

/** 统一提取 ACTION_VIEW(intent.data) 与 ACTION_SEND(EXTRA_STREAM / clipData)。 */
fun extractIncomingUri(intent: Intent?): Uri? {
    if (intent == null) return null
    return when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> extractSendStream(intent)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: intent.data
        else -> null
    }
}

private fun extractSendStream(intent: Intent): Uri? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        legacyStreamExtra(intent)
    }
}.getOrNull()

@Suppress("DEPRECATION")
private fun legacyStreamExtra(intent: Intent): Uri? =
    intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri

/** 本机文件读取权限：API 30+ 为「所有文件访问权限」，API 26–29 为 READ_EXTERNAL_STORAGE。 */
object StoragePermissionHelper {
    fun hasFullFileAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        val packageUri = Uri.parse("package:${context.packageName}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appSpecific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
            if (appSpecific.resolves(context)) return appSpecific
            val allFiles = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            if (allFiles.resolves(context)) return allFiles
        }
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    }

    private fun Intent.resolves(context: Context): Boolean =
        runCatching { resolveActivity(context.packageManager) != null }.getOrDefault(false)
}
