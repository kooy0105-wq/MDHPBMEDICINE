package com.example.ui.screens

import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BpCategory
import com.example.data.PPG_ESTIMATE_TAG
import com.example.data.UiState
import com.example.ppg.PpgCalibration
import com.example.ppg.PpgFrameAnalyzer
import com.example.ppg.PpgLiveSnapshot
import com.example.ppg.PpgMeasurementResult
import com.example.ppg.PpgSessionEngine
import com.example.ui.components.BpStatusBadge
import com.example.ui.theme.BpElevatedBg
import com.example.ui.theme.BpElevatedFg
import com.example.ui.theme.CopperSecondary
import com.example.ui.theme.FlameTertiary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateDarkBg
import com.example.ui.theme.VerdigrisContainer
import com.example.ui.theme.VerdigrisPrimary
import com.example.viewmodel.BpViewModel
import java.util.concurrent.Executors

private const val PPG_TAG = "PpgMeasureSection"

@Composable
fun PpgMeasureSection(
    viewModel: BpViewModel,
    onNavigateToTracker: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val calibration by viewModel.ppgCalibration.collectAsStateWithLifecycle()
    val recordsState by viewModel.recordsState.collectAsStateWithLifecycle()

    val latestCuffRecord = remember(recordsState) {
        (recordsState as? UiState.Success)?.data?.firstOrNull { !it.isPpgEstimate }
    }

    var isMeasuring by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var liveSnapshot by remember {
        mutableStateOf(
            PpgLiveSnapshot(
                progress = 0f,
                elapsedSeconds = 0,
                totalSeconds = 15,
                fingerDetected = false,
                currentBpm = null,
                waveform = emptyList(),
                redRatio = 0f
            )
        )
    }
    var measurementResult by remember { mutableStateOf<PpgMeasurementResult?>(null) }
    var showCalibrationDialog by remember { mutableStateOf(false) }

    val sessionEngine = remember { PpgSessionEngine(durationMs = 15_000L) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    fun releaseTorchAndCamera() {
        runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        boundCamera = null
        runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
    }

    // 화면 이탈, 모드 전환, 백그라운드 전환 시 플래시(Torch) 및 카메라 리소스 해제 보장
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                isMeasuring = false
                releaseTorchAndCamera()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            isMeasuring = false
            releaseTorchAndCamera()
            analysisExecutor.shutdown()
        }
    }

    if (showCalibrationDialog) {
        PpgCalibrationDialog(
            current = calibration,
            latestCuffSys = latestCuffRecord?.systolic?.toInt(),
            latestCuffDia = latestCuffRecord?.diastolic?.toInt(),
            latestCuffPulse = latestCuffRecord?.pulse?.toInt(),
            onDismiss = { showCalibrationDialog = false },
            onSave = { sys, dia, pulse ->
                if (viewModel.updatePpgCalibration(sys, dia, pulse)) {
                    showCalibrationDialog = false
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. 기준 보정 혈압 설정 바
        Surface(
            color = VerdigrisContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, VerdigrisPrimary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "기준 보정 혈압 (실제 혈압계 기준)",
                        style = MaterialTheme.typography.labelMedium,
                        color = VerdigrisPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${calibration.refSystolic} / ${calibration.refDiastolic} mmHg · 기준 맥박 ${calibration.refPulse} bpm",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = { showCalibrationDialog = true },
                    enabled = !isMeasuring,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("ppg_calibration_button")
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("보정 설정")
                }
            }
        }

        when {
            measurementResult != null -> {
                val result = measurementResult!!
                PpgResultCard(
                    result = result,
                    onSave = {
                        viewModel.savePpgEstimate(result) {
                            measurementResult = null
                            onNavigateToTracker()
                        }
                    },
                    onFillForm = {
                        viewModel.applyPpgResultToForm(result)
                        measurementResult = null
                        onNavigateToTracker()
                    },
                    onRemeasure = {
                        measurementResult = null
                        sessionEngine.reset()
                        cameraError = null
                        liveSnapshot = PpgLiveSnapshot(0f, 0, 15, false, null, emptyList(), 0f)
                        isMeasuring = true
                    }
                )
            }

            isMeasuring -> {
                // 2. 측정 중 카드 (실시간 CameraX ImageAnalysis + Torch + 파형 그래프)
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.5.dp,
                        if (liveSnapshot.fingerDetected) VerdigrisPrimary else CopperSecondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 경량 CameraX Preview + ImageAnalysis 바인딩 (삼성 기기 노출 안정화 + 플래시 ON)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(SlateDarkBg)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    val previewView = PreviewView(ctx).apply {
                                        scaleType = PreviewView.ScaleType.FILL_CENTER
                                    }
                                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                                    providerFuture.addListener({
                                        try {
                                            val provider = providerFuture.get()
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            @Suppress("DEPRECATION")
                                            val analysis = ImageAnalysis.Builder()
                                                .setTargetResolution(Size(320, 240))
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()

                                            val mainExecutor = ContextCompat.getMainExecutor(ctx)
                                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                                try {
                                                    val metrics = PpgFrameAnalyzer.extractMetrics(imageProxy)
                                                    val nowMs = System.currentTimeMillis()
                                                    mainExecutor.execute {
                                                        if (!isMeasuring) return@execute
                                                        val (snap, finished) = sessionEngine.onFrame(
                                                            timestampMs = nowMs,
                                                            metrics = metrics,
                                                            calibration = calibration
                                                        )
                                                        liveSnapshot = snap
                                                        if (finished != null) {
                                                            isMeasuring = false
                                                            releaseTorchAndCamera()
                                                            measurementResult = finished
                                                        }
                                                    }
                                                } catch (e: Throwable) {
                                                    Log.w(PPG_TAG, "PPG frame analysis warning", e)
                                                } finally {
                                                    imageProxy.close()
                                                }
                                            }

                                            provider.unbindAll()
                                            val camera = provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                analysis
                                            )
                                            boundCamera = camera
                                            camera.cameraControl.enableTorch(true)
                                            cameraError = null
                                        } catch (e: Throwable) {
                                            Log.e(PPG_TAG, "PPG CameraX bind failed", e)
                                            cameraError = "후면 카메라/플래시를 시작하지 못했습니다: ${e.localizedMessage ?: "장치 오류"}"
                                            isMeasuring = false
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            Surface(
                                color = if (liveSnapshot.fingerDetected) {
                                    VerdigrisPrimary.copy(alpha = 0.88f)
                                } else {
                                    Color(0xFFB91C1C).copy(alpha = 0.90f)
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = if (liveSnapshot.fingerDetected) {
                                        "손가락 감지됨 · 플래시 측정 진행 중"
                                    } else {
                                        "후면 카메라와 플래시 위에 손가락 끝을 가볍게 밀착해 주세요"
                                    },
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        // 진행률 + 실시간 심박수
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "측정 진행률 (${liveSnapshot.elapsedSeconds}/${liveSnapshot.totalSeconds}초)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${(liveSnapshot.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold,
                                    color = VerdigrisPrimary
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = null,
                                    tint = FlameTertiary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = liveSnapshot.currentBpm?.let { "$it bpm" } ?: "-- bpm",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { liveSnapshot.progress },
                            color = if (liveSnapshot.fingerDetected) VerdigrisPrimary else CopperSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )

                        // 실시간 맥박 파형 Canvas 그래프
                        PpgWaveformCanvas(
                            samples = liveSnapshot.waveform,
                            fingerDetected = liveSnapshot.fingerDetected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                        )

                        if (!liveSnapshot.fingerDetected) {
                            Surface(
                                color = BpElevatedBg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "후면 카메라와 플래시 위에 손가락 끝을 가볍게 밀착해 주세요. 너무 세게 누르면 혈류가 막혀 파형이 약해집니다. (손가락을 대면 측정이 자동 이어집니다)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BpElevatedFg,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                isMeasuring = false
                                releaseTorchAndCamera()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("ppg_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("측정 중지 (플래시 끄기)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            else -> {
                // 3. 측정 대기 안내 카드
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = FlameTertiary.copy(alpha = 0.14f),
                            shape = CircleShape,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Fingerprint,
                                    contentDescription = null,
                                    tint = FlameTertiary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Text(
                            text = "손가락 광용적맥파(PPG) 15초 측정",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "측정 시작을 누르면 후면 플래시가 자동으로 켜집니다.\n검지 손가락 끝을 후면 카메라 렌즈와 플래시에 가볍게 밀착한 채 15초간 움직이지 마세요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        if (cameraError != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = cameraError!!,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Button(
                            onClick = {
                                cameraError = null
                                measurementResult = null
                                sessionEngine.reset()
                                liveSnapshot = PpgLiveSnapshot(0f, 0, 15, false, null, emptyList(), 0f)
                                isMeasuring = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FlameTertiary),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("ppg_start_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "측정 시작 (플래시 자동 ON)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "※ 카메라 PPG 혈압은 기준 보정 혈압과 맥파 변화로 산출한 참고용 추정치([PPG 추정치])이며, 의료용 커프 혈압계를 대체하지 않습니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PpgWaveformCanvas(
    samples: List<Float>,
    fingerDetected: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = if (fingerDetected) FlameTertiary else CopperSecondary.copy(alpha = 0.45f)
    val gridColor = Color(0xFF334155)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SlateDarkBg)
            .border(1.dp, VerdigrisPrimary.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val w = size.width
            val h = size.height
            val midY = h / 2f

            // 미세한 의료 모니터 격자선
            for (i in 1..3) {
                val y = h * (i / 4f)
                drawLine(gridColor.copy(alpha = 0.5f), Offset(0f, y), Offset(w, y), strokeWidth = 1.2f)
            }
            for (i in 1..7) {
                val x = w * (i / 8f)
                drawLine(gridColor.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }

            if (samples.size >= 2) {
                val stepX = w / (samples.size - 1).coerceAtLeast(1)
                val amp = h * 0.40f
                val path = Path().apply {
                    moveTo(0f, midY - samples.first() * amp)
                    for (i in 1 until samples.size) {
                        lineTo(i * stepX, midY - samples[i] * amp)
                    }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(
                        width = 5f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            } else {
                drawLine(
                    color = VerdigrisPrimary.copy(alpha = 0.55f),
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 3f
                )
            }
        }
        Text(
            text = "실시간 PPG 맥파 (0.7~3.5Hz)",
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun PpgResultCard(
    result: PpgMeasurementResult,
    onSave: () -> Unit,
    onFillForm: () -> Unit,
    onRemeasure: () -> Unit
) {
    val category = BpCategory.evaluate(result.estimatedSystolic, result.estimatedDiastolic)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, VerdigrisPrimary.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = CopperSecondary,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = PPG_ESTIMATE_TAG,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = result.signalQualityLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = VerdigrisPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
                BpStatusBadge(category = category)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PpgMetricBox(
                    label = "추정 혈압",
                    value = "${result.estimatedSystolic}/${result.estimatedDiastolic}",
                    unit = "mmHg",
                    modifier = Modifier.weight(1.3f)
                )
                PpgMetricBox(
                    label = "심박수",
                    value = result.bpm.toString(),
                    unit = "bpm",
                    modifier = Modifier.weight(0.85f)
                )
                PpgMetricBox(
                    label = "심박변이도",
                    value = result.rmssdMs.toString(),
                    unit = "RMSSD ms",
                    modifier = Modifier.weight(0.95f)
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "기준 보정 혈압(${result.calibration.refSystolic}/${result.calibration.refDiastolic} mmHg, 맥박 ${result.calibration.refPulse}bpm)과 측정된 맥파 상승시간(${result.avgRiseTimeMs}ms)을 기반으로 계산된 참고용 추정치입니다. 실제 혈압계 측정 기록과 구분되어 '$PPG_ESTIMATE_TAG' 배지로 저장됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSave,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("ppg_save_result_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("추정치 저장")
                }
                OutlinedButton(
                    onClick = onFillForm,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("ppg_fill_form_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("입력칸 채우기")
                }
            }

            OutlinedButton(
                onClick = onRemeasure,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ppg_remeasure_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("다시 측정하기")
            }
        }
    }
}

@Composable
private fun PpgMetricBox(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.Bold
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PpgCalibrationDialog(
    current: PpgCalibration,
    latestCuffSys: Int?,
    latestCuffDia: Int?,
    latestCuffPulse: Int?,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var sys by remember { mutableStateOf(current.refSystolic.toString()) }
    var dia by remember { mutableStateOf(current.refDiastolic.toString()) }
    var pulse by remember { mutableStateOf(current.refPulse.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PPG 기준 보정 혈압 설정") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "실제 혈압계로 측정한 본인의 평소 혈압을 입력하면 카메라 PPG 추정 정확도가 높아집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (latestCuffSys != null && latestCuffDia != null) {
                    OutlinedButton(
                        onClick = {
                            sys = latestCuffSys.toString()
                            dia = latestCuffDia.toString()
                            if (latestCuffPulse != null) pulse = latestCuffPulse.toString()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("최근 혈압계 기록(${latestCuffSys}/${latestCuffDia}) 불러오기")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sys,
                        onValueChange = { sys = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("수축기") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dia,
                        onValueChange = { dia = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("이완기") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = pulse,
                        onValueChange = { pulse = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("맥박") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(sys, dia, pulse) }) {
                Text("저장", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}
