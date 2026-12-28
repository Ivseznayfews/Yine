package org.yine.browser.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import org.yine.browser.R
import org.yine.browser.data.Tools
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun ScanScreen(browser: Browser, actions: Actions) {
    val context = LocalContext.current
    val owner = LocalActivity.current as LifecycleOwner
    val tab = browser.tab
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var failed by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted && !asked) { asked = true; request.launch(Manifest.permission.CAMERA) }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { granted = allowed(); resumed = true }
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val dark = Color(0xff0b1326)
    Box(Modifier.fillMaxSize().background(dark).safeDrawingPadding()) {
        if (granted && resumed && !failed) {
            val preview = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
            AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
            DisposableEffect(preview, owner, tab) {
                val main = ContextCompat.getMainExecutor(context)
                val worker = Executors.newSingleThreadExecutor()
                val stopped = AtomicBoolean(false)
                val camera = LifecycleCameraController(context)
                var last = 0L
                val init = camera.initializationFuture
                init.addListener({
                    if (!stopped.get()) runCatching {
                        init.get()
                        camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                        camera.cameraSelector = if (camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                            CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                        camera.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        camera.setImageAnalysisAnalyzer(worker) { frame ->
                            try {
                                val now = SystemClock.elapsedRealtime()
                                if (stopped.get() || now - last < 120) return@setImageAnalysisAnalyzer
                                last = now
                                val y = frame.planes.firstOrNull() ?: return@setImageAnalysisAnalyzer
                                if (y.pixelStride != 1) return@setImageAnalysisAnalyzer
                                val buffer = y.buffer.duplicate()
                                val bytes = ByteArray(buffer.remaining())
                                buffer.get(bytes)
                                val code = Tools.scanFrame(bytes, frame.width, frame.height, y.rowStride)
                                if (!code.isNullOrBlank()) main.execute {
                                    if (!stopped.get() && resumed && browser.foreground && browser.panel == Panel.SCAN &&
                                        browser.tab === tab && stopped.compareAndSet(false, true)) {
                                        browser.qrResult = code.take(8192)
                                        browser.panel = Panel.QR_READ
                                    }
                                }
                            } finally { frame.close() }
                        }
                        preview.controller = camera
                        camera.bindToLifecycle(owner)
                        hasFlash = camera.cameraInfo?.hasFlashUnit() == true
                    }.onFailure { failed = true }
                }, main)
                onDispose {
                    stopped.set(true)
                    camera.clearImageAnalysisAnalyzer()
                    camera.unbind()
                    preview.controller = null
                    worker.shutdown()
                    hasFlash = false
                    torch = false
                }
            }
            ScanGuide()
            if (hasFlash) TextButton({
                preview.controller?.let { camera ->
                    val target = !torch
                    val toggle = camera.enableTorch(target)
                    toggle.addListener({
                        if (preview.controller === camera) runCatching { toggle.get(); torch = target }
                            .onFailure { browser.notifyUser("无法切换手电筒") }
                    }, ContextCompat.getMainExecutor(context))
                }
            }, Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Text(if (torch) "关闭手电筒" else "手电筒", color = Color.White)
            }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(60.dp)) {
                Action(R.drawable.ic_x, "退出扫码", Color.White) { browser.panel = null }
                Text("扫一扫", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    modifier = Modifier.align(Alignment.Center))
            }
            if (!granted || failed) {
                Column(Modifier.weight(1f).widthIn(max = 440.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Glyph(R.drawable.ic_scan_qr_code, size = 52.dp, tint = Color(0xff8fdfd0))
                    Spacer(Modifier.height(18.dp))
                    Text(if (failed) "相机暂时不可用" else "使用相机扫描二维码", color = Color.White,
                        fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(if (failed) "请检查相机是否被占用，也可以选择相册图片。" else "仅在扫码时使用相机，画面在本机识别。网页无法借此访问相机。",
                        color = Color(0xffc1cee6), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
                    Button({ if (failed) failed = false else request.launch(Manifest.permission.CAMERA) }) {
                        Text(if (failed) "重试" else "允许使用相机")
                    }
                    if (!granted) TextButton({
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri())) }
                    }) { Text("前往系统设置", color = Color(0xffabc4ff)) }
                }
            } else Spacer(Modifier.weight(1f))
            if (granted && !failed) Text("对准二维码，识别后确认打开", color = Color.White, fontSize = 14.sp)
            FilledTonalButton(actions.album, modifier = Modifier.padding(top = 10.dp,bottom = 18.dp)) {
                Glyph(R.drawable.ic_scan_line, size = 18.dp, tint = colors.onSecondaryContainer)
                Spacer(Modifier.width(9.dp))
                Text("从相册选择")
            }
        }
    }
}

@Composable
private fun ScanGuide() {
    Canvas(Modifier.fillMaxSize()) {
        val side = minOf(size.width * .74f, size.height * .52f, 330.dp.toPx())
        val left = (size.width - side) / 2
        val top = (size.height - side) * .43f
        val radius = 23.dp.toPx()
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
            addRoundRect(RoundRect(left,top,left+side,top+side,CornerRadius(radius)))
        }
        drawPath(path,Color(0x92061125))
        val diameter = Size(radius*2,radius*2)
        for (i in 0..3) {
            val pos = Offset(if (i == 0 || i == 3) left else left+side-radius*2,
                if (i < 2) top else top+side-radius*2)
            drawArc(Color(0xff77e6d2),180f + 90f*i,90f,false,pos,diameter,style = Stroke(4.dp.toPx(),cap=StrokeCap.Round))
        }
    }
}
