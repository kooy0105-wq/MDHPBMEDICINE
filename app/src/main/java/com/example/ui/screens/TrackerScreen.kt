package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Save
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
import com.example.data.UiState
import com.example.data.formatRecordsForClipboard
import com.example.data.formatSingleRecordForClipboard
import com.example.ui.components.BpStatusBadge
import com.example.ui.components.MedicalDisclaimerCard
import com.example.ui.components.RatDragonHeroBanner
import com.example.ui.theme.MonoFontFamily
import com.example.viewmodel.BpViewModel

@OptIn(ExperimentalMaterial3Api::class)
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
    val liveCategory = remember(formState.systolic, formState.diastolic) {
        val sys = formState.systolic.toIntOrNull()
        val dia = formState.diastolic.toIntOrNull()
        if (sys != null && dia != null && sys in 40..300 && dia in 20..200) {
            BpCategory.evaluate(sys, dia)
        } else {
            null
        }
    }

    val clipboardPreviewText = remember(records, clipboardFilter) {
        formatRecordsForClipboard(records, clipboardFilter)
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
                            placeholder = { Text("예: 왼팔 측정, 컨디션 양호") },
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

            // 2. Clipboard copy preview card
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
                            text = "클립보드 복사 미리보기",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ClipboardFilterMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = clipboardFilter == mode,
                                    onClick = { viewModel.setClipboardFilter(mode) },
                                    label = {
                                        Text(
                                            text = when (mode) {
                                                ClipboardFilterMode.ALL -> "전체"
                                                ClipboardFilterMode.TODAY -> "오늘만"
                                                ClipboardFilterMode.LATEST -> "최근 1건"
                                            },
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
                                    "저장된 혈압 기록이 여기에 자동으로 정리됩니다."
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Button(
                            onClick = {
                                copyToClipboard(
                                    label = "쥐룡 혈압 기록",
                                    text = clipboardPreviewText,
                                    successMsg = "클립보드에 복사 완료! 원하는 곳에 붙여넣으세요."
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
                            Text("클립보드에 복사하기")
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${record.systolic} / ${record.diastolic} mmHg",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                        fontWeight = FontWeight.Bold
                    )
                    BpStatusBadge(category = record.category)
                }
                val pulseLabel = record.pulse?.let { "맥박 ${it} bpm" } ?: "맥박 미입력"
                val sourceLabel = when (record.source) {
                    "camera" -> "카메라 스캔"
                    "photo" -> "사진 분석"
                    else -> "직접 입력"
                }
                Text(
                    text = "${record.displayTime} · ${record.measureTime} · $pulseLabel · $sourceLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
