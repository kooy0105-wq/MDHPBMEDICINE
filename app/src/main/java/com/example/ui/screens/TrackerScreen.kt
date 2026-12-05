package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BpCategory
import com.example.data.BpRecord
import com.example.data.ClipboardFilterMode
import com.example.data.MeasureTimeOptions
import com.example.data.MeasurementArm
import com.example.data.MeasurementPosture
import com.example.data.PPG_ESTIMATE_TAG
import com.example.data.UiState
import com.example.data.currentDateKeyAndDisplayTime
import com.example.data.formatRecordsForClipboard
import com.example.data.formatSingleRecordForClipboard
import com.example.ui.components.BpStatusBadge
import com.example.ui.components.MedicalDisclaimerCard
import com.example.ui.components.RatDragonHeroBanner
import com.example.ui.theme.BpHighBg
import com.example.ui.theme.BpHighFg
import com.example.ui.theme.CopperSecondary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VerdigrisPrimary
import com.example.viewmodel.BpViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackerScreen(
    viewModel: BpViewModel,
    onNavigateToCamera: () -> Unit,
    onSignOutClick: () -> Unit
) {
    val recordsState by viewModel.recordsState.collectAsStateWithLifecycle()
    val formState by viewModel.formState.collectAsStateWithLifecycle()
    val clipboardFilter by viewModel.clipboardFilter.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var measureDropdownExpanded by remember { mutableStateOf(false) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }

    val records = (recordsState as? UiState.Success)?.data.orEmpty()
    val sysVal = formState.systolic.toIntOrNull()
    val diaVal = formState.diastolic.toIntOrNull()
    val isInvertedValues = sysVal != null && diaVal != null && sysVal <= diaVal
    val liveCategory = remember(sysVal, diaVal) {
        if (sysVal != null && diaVal != null && sysVal in 50..280 && diaVal in 30..180 && sysVal > diaVal) {
            BpCategory.evaluate(sysVal, diaVal)
        } else {
            null
        }
    }
    val livePpMap = remember(sysVal, diaVal) {
        if (sysVal != null && diaVal != null && sysVal > diaVal) {
            val pp = sysVal - diaVal
            val map = (diaVal + pp / 3.0).roundToInt()
            pp to map
        } else {
            null
        }
    }

    val clipboardPreviewText = remember(records, clipboardFilter) {
        formatRecordsForClipboard(records, clipboardFilter)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val json = viewModel.buildBackupJson()
        if (json == null) {
            viewModel.showMessage("내보낼 혈압 기록이 없습니다.")
            return@rememberLauncherForActivityResult
        }
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("파일을 열 수 없습니다.")
        }.onSuccess {
            viewModel.showMessage("JSON 백업 파일이 저장되었습니다.")
        }.onFailure { err ->
            viewModel.showMessage("백업 저장 실패: ${err.localizedMessage ?: "파일 오류"}")
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("파일을 읽을 수 없습니다.")
        }.onSuccess { jsonText ->
            viewModel.importBackupJson(jsonText)
        }.onFailure { err ->
            viewModel.showMessage("백업 파일 읽기 실패: ${err.localizedMessage ?: "파일 오류"}")
        }
    }

    fun copyToClipboard(label: String, text: String, successMsg: String) {
        if (text.isBlank()) {
            viewModel.showMessage("복사할 혈압 기록이 없습니다.")
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        viewModel.showMessage(successMsg)
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("전체 기록 삭제") },
            text = { Text("저장된 모든 혈압 기록(${records.size}건)을 삭제하시겠습니까? 이 작업은 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDialog = false
                        viewModel.deleteAllRecords()
                    },
                    modifier = Modifier.testTag("confirm_delete_all_button")
                ) {
                    Text("전체 삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("취소")
                }
            }
        )
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "hero") {
                RatDragonHeroBanner(
                    latestRecord = records.firstOrNull(),
                    totalCount = records.size,
                    isGuestMode = viewModel.isGuestMode,
                    onQuickCameraClick = onNavigateToCamera,
                    onSignOutClick = onSignOutClick
                )
            }

            // 1. New BP measurement input card
            item(key = "entry_card") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
                            Text(
                                text = "새 혈압 측정 기록",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            BpStatusBadge(category = liveCategory)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = formState.systolic,
                                onValueChange = viewModel::updateSystolic,
                                label = { Text("수축기") },
                                placeholder = { Text("120") },
                                suffix = { Text("mmHg", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                isError = isInvertedValues,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("systolic_input")
                            )
                            OutlinedTextField(
                                value = formState.diastolic,
                                onValueChange = viewModel::updateDiastolic,
                                label = { Text("이완기") },
                                placeholder = { Text("80") },
                                suffix = { Text("mmHg", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                isError = isInvertedValues,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("diastolic_input")
                            )
                            OutlinedTextField(
                                value = formState.pulse,
                                onValueChange = viewModel::updatePulse,
                                label = { Text("맥박") },
                                placeholder = { Text("72") },
                                suffix = { Text("bpm", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pulse_input")
                            )
                        }

                        if (isInvertedValues) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "수축기가 이완기보다 낮습니다.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = viewModel::swapFormSystolicDiastolic,
                                        modifier = Modifier.testTag("swap_form_bp_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SwapHoriz,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("교정하기", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else if (livePpMap != null) {
                            val (pp, map) = livePpMap
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "맥압(PP) $pp mmHg · 평균동맥압(MAP) $map mmHg",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (pp >= 60) {
                                        Text(
                                            text = "맥압 넓음",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }

                        if (liveCategory == BpCategory.CRISIS) {
                            Surface(
                                color = BpHighBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, BpHighFg.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = BpHighFg,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "고혈압 위기 구간(180/120 초과)입니다. 5분간 안정을 취한 뒤 재측정하시고, 높은 수치가 지속되거나 흉통·호흡곤란·어지럼증이 있다면 즉시 진료를 받으세요.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BpHighFg
                                    )
                                }
                            }
                        }

                        // Measurement arm & posture chips
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MeasurementArm.entries.forEach { armOption ->
                                FilterChip(
                                    selected = formState.arm == armOption,
                                    onClick = { viewModel.updateArm(armOption) },
                                    label = { Text(armOption.labelKo) },
                                    modifier = Modifier.testTag("arm_chip_${armOption.code.lowercase()}")
                                )
                            }
                            MeasurementPosture.entries.forEach { postureOption ->
                                FilterChip(
                                    selected = formState.posture == postureOption,
                                    onClick = { viewModel.updatePosture(postureOption) },
                                    label = { Text(postureOption.labelKo) },
                                    modifier = Modifier.testTag("posture_chip_${postureOption.code.lowercase()}")
                                )
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = measureDropdownExpanded,
                            onExpandedChange = { measureDropdownExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = formState.measureTime,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("측정 시점") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = measureDropdownExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("measure_time_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = measureDropdownExpanded,
                                onDismissRequest = { measureDropdownExpanded = false }
                            ) {
                                MeasureTimeOptions.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            viewModel.updateMeasureTime(option)
                                            measureDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = formState.memo,
                            onValueChange = viewModel::updateMemo,
                            label = { Text("특이사항 메모 (선택)") },
                            placeholder = { Text("예: 혈압약 복용 후, 컨디션 양호") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("memo_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = viewModel::saveFormRecord,
                                enabled = !formState.isSaving,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(2f)
                                    .height(50.dp)
                                    .testTag("save_bp_button")
                            ) {
                                if (formState.isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("기록 저장하기")
                                }
                            }
                            OutlinedButton(
                                onClick = viewModel::clearForm,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("clear_form_button")
                            ) {
                                Text("지우기")
                            }
                        }
                    }
                }
            }

            // 2. Hospital-ready clipboard report & JSON backup card
            item(key = "clipboard_card") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "병원 제출용 리포트 · 클립보드 복사",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ClipboardFilterMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = clipboardFilter == mode,
                                    onClick = { viewModel.setClipboardFilter(mode) },
                                    label = {
                                        Text(
                                            text = mode.labelKo,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    modifier = Modifier.testTag("clipboard_filter_${mode.name.lowercase()}")
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = clipboardPreviewText.ifBlank {
                                    "저장된 혈압 기록이 병원 진료용 리포트 형식으로 자동 정리됩니다."
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Button(
                            onClick = {
                                copyToClipboard(
                                    label = "쥐룡 혈압 리포트",
                                    text = clipboardPreviewText,
                                    successMsg = "클립보드에 복사 완료! 카카오톡·메모·진료 기록에 붙여넣으세요."
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("copy_clipboard_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("리포트 클립보드에 복사하기")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (records.isEmpty()) {
                                        viewModel.showMessage("내보낼 혈압 기록이 없습니다.")
                                    } else {
                                        val dateKey = currentDateKeyAndDisplayTime().first
                                        exportBackupLauncher.launch("mdhpb_backup_$dateKey.json")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_json_backup_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("JSON 백업", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(
                                onClick = {
                                    importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("import_json_backup_button")
                            ) {
                                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("JSON 복원", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // 3. History header
            item(key = "history_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "누적 측정 내역 (${records.size}건)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (records.isNotEmpty()) {
                        TextButton(
                            onClick = { showDeleteAllDialog = true },
                            modifier = Modifier.testTag("delete_all_records_button")
                        ) {
                            Icon(
                                Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("전체 삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            when (val state = recordsState) {
                is UiState.Loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                is UiState.Error -> {
                    item(key = "error") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    if (state.data.isEmpty()) {
                        item(key = "empty") {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "아직 저장된 혈압 기록이 없습니다. 위에서 수치를 입력하거나 카메라로 혈압계를 스캔해 보세요.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(state.data, key = { it.id }) { record ->
                            BpRecordItemCard(
                                record = record,
                                onCopy = {
                                    copyToClipboard(
                                        label = "혈압 기록 1건",
                                        text = formatSingleRecordForClipboard(record),
                                        successMsg = "해당 혈압 기록 1건이 복사되었습니다."
                                    )
                                },
                                onDelete = { viewModel.deleteRecord(record.id) }
                            )
                        }
                    }
                }
            }

            item(key = "disclaimer") {
                MedicalDisclaimerCard()
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun BpRecordItemCard(
    record: BpRecord,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bp_record_card_${record.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${record.systolic} / ${record.diastolic} mmHg",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                        fontWeight = FontWeight.Bold
                    )
                    BpStatusBadge(category = record.category)
                }
                if (record.isPpgEstimate) {
                    Surface(
                        color = CopperSecondary,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = PPG_ESTIMATE_TAG,
                            color = androidx.compose.ui.graphics.Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                val pulseLabel = record.pulse?.let { "맥박 ${it} bpm" } ?: "맥박 미입력"
                val sourceLabel = when {
                    record.isPpgEstimate -> "손가락 PPG"
                    record.source == "camera" -> "카메라 스캔"
                    record.source == "photo" -> "사진 분석"
                    else -> "직접 입력"
                }
                Text(
                    text = "${record.displayTime} · ${record.measureTime} (${record.armEnum.labelKo}·${record.postureEnum.labelKo})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$pulseLabel · PP ${record.pulsePressure} · MAP ${record.meanArterialPressure} · $sourceLabel",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = VerdigrisPrimary
                )
                if (record.memo.isNotBlank()) {
                    Text(
                        text = "메모: ${record.memo}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("copy_record_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "기록 복사",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_record_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "기록 삭제",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
