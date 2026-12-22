package io.portfoliomanager.android.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface as AndroidSurface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import io.portfoliomanager.android.data.AssetSyncPreview
import io.portfoliomanager.android.data.LanSyncQrPayload
import io.portfoliomanager.android.ui.theme.LocalLedgerTheme
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 局域网扫码双向覆盖同步界面（ADR 0015）：
 * - 使用原生 Camera2 + ZXing 实时识别 Mac 端二维码（零 GMS 依赖）；
 * - 支持手动粘贴配对码回退；
 * - 识别方向后自动分流：mac_to_android 先拉取预览确认再覆盖，android_to_mac 确认后推送到 Mac。
 */
@Composable
fun LanSyncDialog(
    state: MainUiState,
    onParseQr: (String) -> Result<LanSyncQrPayload>,
    onFetchPreview: (LanSyncQrPayload, (Result<AssetSyncPreview>) -> Unit) -> Unit,
    onConfirmOverwrite: ((Result<AssetSyncPreview>) -> Unit) -> Unit,
    onPushToMac: (LanSyncQrPayload, (Result<Unit>) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val theme = LocalLedgerTheme.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
    }

    var manualMode by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var pendingPushPayload by remember { mutableStateOf<LanSyncQrPayload?>(null) }
    var receivedPreview by remember { mutableStateOf<AssetSyncPreview?>(null) }
    var scannerPaused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun handleQrText(raw: String) {
        localError = null
        val parsed = onParseQr(raw)
        val payload = parsed.getOrElse { err ->
            localError = err.message ?: "二维码格式无效"
            scannerPaused = false
            return
        }
        scannerPaused = true
        when (payload.dir) {
            LanSyncQrPayload.DIRECTION_MAC_TO_ANDROID -> {
                busyMessage = "正在从 ${payload.device.ifBlank { payload.host }} 读取资产摘要…"
                onFetchPreview(payload) { res ->
                    busyMessage = null
                    res.onSuccess { preview ->
                        receivedPreview = preview
                    }.onFailure { err ->
                        localError = err.message ?: "读取 Mac 资产失败"
                        scannerPaused = false
                    }
                }
            }
            LanSyncQrPayload.DIRECTION_ANDROID_TO_MAC -> {
                pendingPushPayload = payload
            }
            else -> {
                localError = "不支持的同步方向"
                scannerPaused = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = theme.pageBg,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "局域网扫码同步",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = theme.inkPrimary,
                        )
                        Text(
                            text = "扫描 Mac 端「局域网同步」二维码（仅覆盖投资资产，保留本机账本）",
                            style = MaterialTheme.typography.labelSmall,
                            color = theme.textMuted,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", tint = theme.inkPrimary)
                    }
                }

                Spacer(Modifier.height(12.dp))

                when {
                    busyMessage != null || state.lanSyncBusy -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = theme.primary)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = busyMessage ?: "正在同步…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = theme.textSecondary,
                                )
                            }
                        }
                    }

                    receivedPreview != null -> {
                        val preview = receivedPreview!!
                        SectionCard(
                            title = "确认覆盖本机投资资产",
                            subtitle = "确认后将先自动备份本机完整数据，再以 Mac 资产覆盖本机投资模块。",
                        ) {
                            SyncInfoRow("来源设备", preview.deviceName.ifBlank { "Mac" })
                            SyncInfoRow("导出时间", preview.exportedAt.ifBlank { "刚刚" })
                            SyncInfoRow("标的数量", "${preview.assetCount} 只")
                            SyncInfoRow("持仓记录", "${preview.holdingCount} 条")
                            SyncInfoRow("策略分组", "${preview.strategyGroupCount} 个")
                            Spacer(Modifier.height(10.dp))
                            InfoBanner(
                                text = "本机资金账户、信用账户、应收/应付账户及全部记账流水将完整保留，不会被覆盖。",
                                color = theme.primary,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SecondaryActionButton(
                                    text = "取消重扫",
                                    onClick = {
                                        receivedPreview = null
                                        scannerPaused = false
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                PrimaryActionButton(
                                    text = "自动备份并覆盖",
                                    onClick = {
                                        busyMessage = "正在备份并覆盖投资资产…"
                                        onConfirmOverwrite { res ->
                                            busyMessage = null
                                            res.onSuccess {
                                                receivedPreview = null
                                                onDismiss()
                                            }.onFailure { err ->
                                                localError = err.message ?: "覆盖失败"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1.3f),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    pendingPushPayload != null -> {
                        val payload = pendingPushPayload!!
                        SectionCard(
                            title = "确认推送资产到 Mac",
                            subtitle = "推送后需在 Mac 端弹窗点击确认才会执行覆盖（Mac 财务分析季报不受影响）。",
                        ) {
                            SyncInfoRow("目标设备", payload.device.ifBlank { payload.host })
                            SyncInfoRow("局域网地址", "${payload.host}:${payload.port}")
                            SyncInfoRow("本机持仓数", "${state.snapshot.holdings.size} 条")
                            SyncInfoRow("本机策略分组", "${state.strategyGroups.size} 个")
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SecondaryActionButton(
                                    text = "取消",
                                    onClick = {
                                        pendingPushPayload = null
                                        scannerPaused = false
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                PrimaryActionButton(
                                    text = "推送到 Mac",
                                    onClick = {
                                        busyMessage = "正在推送资产到 Mac…"
                                        onPushToMac(payload) { res ->
                                            busyMessage = null
                                            res.onSuccess {
                                                pendingPushPayload = null
                                                onDismiss()
                                            }.onFailure { err ->
                                                localError = err.message ?: "推送失败"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1.3f),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    manualMode || !hasCameraPermission -> {
                        SectionCard(
                            title = "粘贴 Mac 配对码",
                            subtitle = if (!hasCameraPermission) "未授予相机权限，可直接粘贴 Mac 端复制的配对码，或重新授权相机。" else "粘贴 Mac 端「复制配对码」得到的 JSON 字符串。",
                        ) {
                            LedgerTextField(
                                value = manualText,
                                onValueChange = { manualText = it },
                                label = "配对码 JSON",
                                placeholder = "{\"v\":1,\"dir\":...}",
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SecondaryActionButton(
                                    text = if (hasCameraPermission) "返回相机扫码" else "授予相机权限",
                                    onClick = {
                                        if (hasCameraPermission) {
                                            manualMode = false
                                        } else {
                                            permissionLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                PrimaryActionButton(
                                    text = "连接同步",
                                    onClick = { handleQrText(manualText) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            Camera2QrScannerView(
                                paused = scannerPaused,
                                onQrDetected = { text -> handleQrText(text) },
                                onCameraError = { err -> localError = err },
                            )
                            Box(
                                modifier = Modifier
                                    .size(220.dp)
                                    .border(
                                        BorderStroke(2.5.dp, theme.accent),
                                        RoundedCornerShape(16.dp),
                                    ),
                            )
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 18.dp),
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.62f),
                            ) {
                                Text(
                                    text = "请将 Mac 端二维码置于取景框内",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SecondaryActionButton(
                            text = "无法扫码？改用粘贴配对码",
                            onClick = { manualMode = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                localError?.let { err ->
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(text = err, color = theme.expense)
                }
            }
        }
    }
}

@Composable
private fun SyncInfoRow(label: String, value: String) {
    val theme = LocalLedgerTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = theme.textMuted)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = theme.inkPrimary)
    }
}

/** 原生 Camera2 + ZXing 二维码扫描视图（无 GMS / CameraX 重依赖）。 */
@SuppressLint("MissingPermission")
@Composable
private fun Camera2QrScannerView(
    paused: Boolean,
    onQrDetected: (String) -> Unit,
    onCameraError: (String) -> Unit,
) {
    val pausedRef = remember { AtomicBoolean(paused) }
    LaunchedEffect(paused) { pausedRef.set(paused) }
    val controller = remember { Camera2QrController(pausedRef, onQrDetected, onCameraError) }

    DisposableEffect(Unit) {
        onDispose { controller.close() }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        controller.open(ctx, surface)
                    }
                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        controller.close()
                        return true
                    }
                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
    )
}

private class Camera2QrController(
    private val paused: AtomicBoolean,
    private val onQrDetected: (String) -> Unit,
    private val onCameraError: (String) -> Unit,
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: AndroidSurface? = null
    private var lastDecodeMs = 0L
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
    }

    @SuppressLint("MissingPermission")
    fun open(context: Context, texture: SurfaceTexture) {
        close()
        val t = HandlerThread("pm-qr-camera").also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (manager == null) {
            onCameraError("无法访问系统相机服务")
            return
        }
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        } ?: manager.cameraIdList.firstOrNull()
        if (cameraId == null) {
            onCameraError("未检测到可用摄像头，请使用粘贴配对码")
            return
        }

        val ir = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
        ir.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (paused.get()) return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                if (now - lastDecodeMs < 180L) return@setOnImageAvailableListener
                lastDecodeMs = now
                val plane = img.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val buf = plane.buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                val rowStride = plane.rowStride
                val w = img.width
                val hImg = img.height
                val yData = if (rowStride == w) {
                    bytes
                } else {
                    ByteArray(w * hImg).also { packed ->
                        for (row in 0 until hImg) {
                            val srcOffset = row * rowStride
                            if (srcOffset + w <= bytes.size) {
                                System.arraycopy(bytes, srcOffset, packed, row * w, w)
                            }
                        }
                    }
                }
                val source = PlanarYUVLuminanceSource(yData, w, hImg, 0, 0, w, hImg, false)
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                val decoded = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
                reader.reset()
                if (decoded != null && decoded.text.isNotBlank()) {
                    paused.set(true)
                    Handler(context.mainLooper).post { onQrDetected(decoded.text) }
                }
            } finally {
                img.close()
            }
        }, h)
        imageReader = ir

        try {
            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        cameraDevice = device
                        texture.setDefaultBufferSize(640, 480)
                        val pSurface = AndroidSurface(texture)
                        previewSurface = pSurface
                        val targets = listOf(pSurface, ir.surface)
                        runCatching {
                            @Suppress("DEPRECATION")
                            device.createCaptureSession(
                                targets,
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        captureSession = session
                                        val req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                            addTarget(pSurface)
                                            addTarget(ir.surface)
                                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                        }
                                        runCatching { session.setRepeatingRequest(req.build(), null, h) }
                                    }
                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        Handler(context.mainLooper).post { onCameraError("相机预览配置失败，请改用粘贴配对码") }
                                    }
                                },
                                h,
                            )
                        }
                    }
                    override fun onDisconnected(device: CameraDevice) { close() }
                    override fun onError(device: CameraDevice, error: Int) {
                        close()
                        Handler(context.mainLooper).post { onCameraError("相机打开失败（错误码 $error），请改用粘贴配对码") }
                    }
                },
                h,
            )
        } catch (err: Exception) {
            onCameraError("打开相机失败：${err.message ?: "未知错误"}")
        }
    }

    fun close() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        runCatching { thread?.quitSafely() }
        thread = null
        handler = null
    }
}
