package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BpCategory
import com.example.ui.components.BpStatusBadge
import com.example.ui.components.MedicalDisclaimerCard
import com.example.ui.theme.CopperSecondary
import com.example.ui.theme.FlameTertiary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateDarkBg
import com.example.ui.theme.VerdigrisPrimary
import com.example.viewmodel.BpViewModel
import com.example.viewmodel.ScanUiState
import kotlin.math.roundToInt

private const val TAG = "CameraScanScreen"

private enum class CameraTabMode(val labelKo: String) {
    LCD_SCAN("혈압계 액정 스캔"),
    FINGER_PPG("손가락 PPG 측정")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScanScreen(
    viewModel: BpViewModel,
    onNavigateToTracker: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()

    var selectedMode by remember { mutableStateOf(CameraTabMode.LCD_SCAN) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            viewModel.showMessage("카메라 권한이 거부되었습니다. 사진 선택 또는 직접 입력을 이용해 주세요.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = decodeScaledBitmapFromUri(context, uri, maxDim = 1280)
            if (bitmap != null) {
                viewModel.scanBpPhoto(bitmap, source = "photo")
            } else {
                viewModel.showMessage("선택한 이미지를 불러오지 못했습니다.")
            }
        }
    }

    val launchPhotoPicker: () -> Unit = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching {
                boundCamera?.cameraControl?.enableTorch(false)
            }
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 상단 모드 전환 탭 (혈압계 액정 스캔 / 손가락 PPG 측정)
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_mode_segmented_row")
            ) {
                CameraTabMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = selectedMode == mode,
                        onClick = {
                            if (selectedMode != mode) {
                                // 모드 전환 전 기존 카메라/플래시 리소스 안전 해제
                                runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                                torchEnabled = false
                                boundCamera = null
                                imageCapture = null
                                runCatching {
                                    ProcessCameraProvider.getInstance(context).get().unbindAll()
                                }
                                selectedMode = mode
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = CameraTabMode.entries.size
                        ),
                        icon = {
                            Icon(
                                imageVector = if (mode == CameraTabMode.LCD_SCAN) {
                                    Icons.Filled.CameraAlt
                                } else {
                                    Icons.Filled.Fingerprint
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("camera_mode_${mode.name.lowercase()}")
                    ) {
                        Text(mode.labelKo, maxLines = 1)
                    }
                }
            }

            if (selectedMode == CameraTabMode.FINGER_PPG) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "손가락 PPG 광용적맥파 측정",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "후면 카메라와 플래시에 손가락을 대고 15초간 심박수(BPM)·심박변이도·보정 기반 혈압 추정치를 측정합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!hasCameraPermission) {
                    CameraPermissionCard(
                        onRequestPermission = {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onPickPhoto = {
                            selectedMode = CameraTabMode.LCD_SCAN
                            launchPhotoPicker()
                        },
                        onManualEntry = onNavigateToTracker
                    )
                } else {
                    PpgMeasureSection(
                        viewModel = viewModel,
                        onNavigateToTracker = onNavigateToTracker
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "카메라 혈압계 스캔",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "혈압계 화면을 촬영하거나 사진을 선택하면 AI 판독 후 바로 확인·수정할 수 있습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = launchPhotoPicker,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("pick_bp_photo_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("사진 선택")
                    }
                }

                when (val state = scanState) {
                is ScanUiState.Idle -> {
                    if (!hasCameraPermission) {
                        CameraPermissionCard(
                            onRequestPermission = {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onPickPhoto = launchPhotoPicker,
                            onManualEntry = onNavigateToTracker
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(380.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(SlateDarkBg)
                                .border(1.5.dp, VerdigrisPrimary.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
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
                                            val capture = ImageCapture.Builder()
                                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                                .build()
                                            provider.unbindAll()
                                            val camera = provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                capture
                                            )
                                            boundCamera = camera
                                            imageCapture = capture
                                            cameraError = null
                                        } catch (e: Exception) {
                                            Log.e(TAG, "CameraX bind failed", e)
                                            cameraError = "카메라를 초기화할 수 없습니다. 사진 선택 또는 직접 입력을 이용해 주세요."
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            // Targeting frame overlay for BP monitor LCD
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .fillMaxWidth(0.78f)
                                    .height(170.dp)
                                    .border(
                                        width = 2.dp,
                                        color = CopperSecondary,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                            )

                            Surface(
                                color = SlateDarkBg.copy(alpha = 0.75f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 14.dp)
                            ) {
                                Text(
                                    text = "혈압계 액정 숫자를 사각형 안에 맞춰주세요",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    boundCamera?.cameraControl?.enableTorch(next)
                                },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(SlateDarkBg.copy(alpha = 0.65f))
                                    .testTag("camera_flash_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                    contentDescription = if (torchEnabled) "플래시 끄기" else "플래시 켜기",
                                    tint = if (torchEnabled) Color(0xFFFFD54F) else Color.White
                                )
                            }

                            if (cameraError != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(14.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = cameraError!!,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = launchPhotoPicker,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("사진 선택")
                                            }
                                            OutlinedButton(
                                                onClick = onNavigateToTracker,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("직접 입력")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val capture = imageCapture
                                if (capture == null) {
                                    viewModel.showMessage("카메라가 준비되지 않았습니다. '사진 선택' 또는 직접 입력을 이용해 주세요.")
                                    return@Button
                                }
                                capture.takePicture(
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bitmap = imageProxyToScaledBitmap(image, maxDim = 1280)
                                            image.close()
                                            if (bitmap != null) {
                                                viewModel.scanBpPhoto(bitmap, source = "camera")
                                            } else {
                                                viewModel.showMessage("촬영된 이미지를 처리하지 못했습니다.")
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            Log.e(TAG, "Capture error", exception)
                                            viewModel.showMessage("사진 촬영 실패: ${exception.localizedMessage ?: "오류"}")
                                        }
                                    }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FlameTertiary),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("camera_capture_button")
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "혈압계 화면 촬영 & AI 판독",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                is ScanUiState.Scanning -> {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            state.preview?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "촬영된 혈압계 사진",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                            }
                            CircularProgressIndicator(color = VerdigrisPrimary)
                            Text(
                                text = "쥐룡 AI가 혈압계 숫자를 판독하고 있습니다...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                is ScanUiState.Success -> {
                    val reading = state.reading
                    ScanReviewEditCard(
                        preview = state.preview,
                        headerTitle = "AI 판독 결과 확인 (신뢰도: ${reading.confidence})",
                        helperNote = reading.notes,
                        isErrorState = false,
                        initialSystolic = reading.systolic?.toString().orEmpty(),
                        initialDiastolic = reading.diastolic?.toString().orEmpty(),
                        initialPulse = reading.pulse?.toString().orEmpty(),
                        onSave = { sys, dia, pulse ->
                            viewModel.saveReviewedScanValues(sys, dia, pulse, state.source) {
                                onNavigateToTracker()
                            }
                        },
                        onFillForm = { sys, dia, pulse ->
                            viewModel.applyValuesToForm(sys, dia, pulse, state.source)
                            viewModel.resetScanState()
                            onNavigateToTracker()
                        },
                        onRescan = viewModel::resetScanState
                    )
                }

                is ScanUiState.Error -> {
                    if (state.preview != null) {
                        ScanReviewEditCard(
                            preview = state.preview,
                            headerTitle = "자동 판독 미인식 · 사진 보며 직접 입력",
                            helperNote = state.message,
                            isErrorState = true,
                            initialSystolic = "",
                            initialDiastolic = "",
                            initialPulse = "",
                            onSave = { sys, dia, pulse ->
                                viewModel.saveReviewedScanValues(sys, dia, pulse, state.source) {
                                    onNavigateToTracker()
                                }
                            },
                            onFillForm = { sys, dia, pulse ->
                                viewModel.applyValuesToForm(sys, dia, pulse, state.source)
                                viewModel.resetScanState()
                                onNavigateToTracker()
                            },
                            onRescan = viewModel::resetScanState
                        )
                    } else {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "혈압계 판독 실패",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = viewModel::resetScanState,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("retry_scan_button")
                                    ) {
                                        Text("다시 시도하기")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.resetScanState()
                                            onNavigateToTracker()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("error_manual_entry_button")
                                    ) {
                                        Text("직접 입력")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }

            MedicalDisclaimerCard()
        }
    }
}

@Composable
private fun ScanReviewEditCard(
    preview: Bitmap?,
    headerTitle: String,
    helperNote: String,
    isErrorState: Boolean,
    initialSystolic: String,
    initialDiastolic: String,
    initialPulse: String,
    onSave: (String, String, String) -> Unit,
    onFillForm: (String, String, String) -> Unit,
    onRescan: () -> Unit
) {
    var sysText by remember(preview, initialSystolic) { mutableStateOf(initialSystolic) }
    var diaText by remember(preview, initialDiastolic) { mutableStateOf(initialDiastolic) }
    var pulseText by remember(preview, initialPulse) { mutableStateOf(initialPulse) }

    val sysInt = sysText.toIntOrNull()
    val diaInt = diaText.toIntOrNull()
    val isInverted = sysInt != null && diaInt != null && sysInt <= diaInt
    val isValidBp = sysInt != null && diaInt != null && sysInt in 50..280 && diaInt in 30..180 && sysInt > diaInt
    val evaluated = if (isValidBp) BpCategory.evaluate(sysInt!!, diaInt!!) else null

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.2.dp,
            color = if (isErrorState) MaterialTheme.colorScheme.error.copy(alpha = 0.55f) else VerdigrisPrimary.copy(alpha = 0.55f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            preview?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "촬영된 혈압계 액정 사진",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isErrorState) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                BpStatusBadge(category = evaluated, placeholderText = "확인 필요")
            }

            if (helperNote.isNotBlank()) {
                Surface(
                    color = if (isErrorState) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = helperNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorState) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Split-view editable numeric verification fields
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = sysText,
                    onValueChange = { sysText = it.filter { c -> c.isDigit() }.take(3) },
                    label = { Text("수축기") },
                    placeholder = { Text("120") },
                    singleLine = true,
                    isError = isInverted,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_review_systolic_input")
                )
                OutlinedTextField(
                    value = diaText,
                    onValueChange = { diaText = it.filter { c -> c.isDigit() }.take(3) },
                    label = { Text("이완기") },
                    placeholder = { Text("80") },
                    singleLine = true,
                    isError = isInverted,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_review_diastolic_input")
                )
                OutlinedTextField(
                    value = pulseText,
                    onValueChange = { pulseText = it.filter { c -> c.isDigit() }.take(3) },
                    label = { Text("맥박") },
                    placeholder = { Text("72") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_review_pulse_input")
                )
            }

            if (isInverted) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "수축기와 이완기가 뒤바뀌었을 수 있습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                val temp = sysText
                                sysText = diaText
                                diaText = temp
                            },
                            modifier = Modifier.testTag("swap_scan_bp_button")
                        ) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("수축기↔이완기 교정", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (isValidBp) {
                val pp = sysInt!! - diaInt!!
                val map = (diaInt + pp / 3.0).roundToInt()
                Text(
                    text = "계산 지표: 맥압(PP) $pp mmHg · 평균동맥압(MAP) $map mmHg",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = VerdigrisPrimary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onSave(sysText, diaText, pulseText) },
                    enabled = isValidBp,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("save_scanned_bp_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("바로 저장")
                }
                OutlinedButton(
                    onClick = { onFillForm(sysText, diaText, pulseText) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("fill_scanned_form_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("입력칸 채우기")
                }
            }

            OutlinedButton(
                onClick = onRescan,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("rescan_camera_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("다시 촬영하기")
            }
        }
    }
}

@Composable
private fun CameraPermissionCard(
    onRequestPermission: () -> Unit,
    onPickPhoto: () -> Unit,
    onManualEntry: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = VerdigrisPrimary.copy(alpha = 0.14f),
                shape = CircleShape,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = null,
                        tint = VerdigrisPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = "카메라 활성화가 필요합니다",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "혈압계 액정 화면을 실시간으로 비추어 수축기·이완기·맥박 수치를 자동 인식합니다. 권한 없이도 갤러리 사진 선택이나 직접 입력을 바로 사용할 수 있습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("request_camera_permission_button")
            ) {
                Text("카메라 권한 허용하기")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickPhoto,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("permission_fallback_pick_photo_button")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("사진 선택")
                }
                OutlinedButton(
                    onClick = onManualEntry,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("permission_fallback_manual_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("직접 입력")
                }
            }
        }
    }
}

internal fun imageProxyToScaledBitmap(image: ImageProxy, maxDim: Int): Bitmap? {
    return try {
        val raw = image.toBitmap()
        val rotation = image.imageInfo.rotationDegrees
        val rotated = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } else {
            raw
        }
        scaleDownBitmap(rotated, maxDim)
    } catch (e: Exception) {
        Log.e(TAG, "Failed converting ImageProxy to Bitmap", e)
        null
    }
}

internal fun decodeScaledBitmapFromUri(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val decoded = BitmapFactory.decodeStream(stream) ?: return null
            scaleDownBitmap(decoded, maxDim)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed decoding URI bitmap", e)
        null
    }
}

private fun scaleDownBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= maxDim && h <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
    val newW = (w * ratio).toInt().coerceAtLeast(1)
    val newH = (h * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
}
