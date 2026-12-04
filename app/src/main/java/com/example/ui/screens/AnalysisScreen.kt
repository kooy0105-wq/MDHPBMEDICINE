package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AnalysisMode
import com.example.data.AnalysisPeriod
import com.example.data.BpAiAnalysis
import com.example.data.BpCategory
import com.example.data.UiState
import com.example.data.computeBpStats
import com.example.data.filterRecordsByPeriod
import com.example.ui.components.BpStatusBadge
import com.example.ui.components.BpTrendChart
import com.example.ui.components.MedicalDisclaimerCard
import com.example.ui.theme.BpElevatedBg
import com.example.ui.theme.BpElevatedFg
import com.example.ui.theme.CopperSecondary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VerdigrisPrimary
import com.example.viewmodel.AnalysisRunState
import com.example.viewmodel.BpViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisScreen(viewModel: BpViewModel) {
    val recordsState by viewModel.recordsState.collectAsStateWithLifecycle()
    val analysesState by viewModel.analysesState.collectAsStateWithLifecycle()
    val runState by viewModel.analysisRunState.collectAsStateWithLifecycle()
    val selectedMode by viewModel.selectedAnalysisMode.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val quickTip by viewModel.quickTip.collectAsStateWithLifecycle()
    val isQuickTipLoading by viewModel.isQuickTipLoading.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val allRecords = (recordsState as? UiState.Success)?.data.orEmpty()
    val filteredRecords = remember(allRecords, selectedPeriod) {
        filterRecordsByPeriod(allRecords, selectedPeriod)
    }
    val stats = remember(filteredRecords) { computeBpStats(filteredRecords) }
    val periodChartLabel = if (selectedPeriod == AnalysisPeriod.ALL) {
        "전체 기간"
    } else {
        "최근 ${selectedPeriod.labelKo}"
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column {
                        Text(
                            text = "혈압 데이터 분석",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "기간별 혈압·맥박 추세, 맥압(PP)·평균동맥압(MAP) 및 AI 정밀 리포트를 확인하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AnalysisPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = selectedPeriod == period,
                                onClick = { viewModel.selectAnalysisPeriod(period) },
                                label = { Text(period.labelKo) },
                                modifier = Modifier.testTag("analysis_period_${period.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // KPI Stats Grid (2x2)
            item(key = "stats_row") {
                if (stats == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "선택한 기간(${selectedPeriod.labelKo})에 기록된 혈압이 없습니다. 혈압 기록을 등록하면 평균 혈압, 맥압(PP), AI 정밀 리포트가 활성화됩니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                } else {
                    val elevatedAndHighCount = stats.stage1Count + stats.stage2Count + stats.crisisCount
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatCard(
                                title = "평균 혈압 (${stats.count}건)",
                                value = "${stats.avgSystolic}/${stats.avgDiastolic}",
                                sub = "최저 ${stats.minSystolic}/${stats.minDiastolic} · 최고 ${stats.maxSystolic}/${stats.maxDiastolic}",
                                modifier = Modifier.weight(1.25f)
                            )
                            StatCard(
                                title = "정상 달성률",
                                value = "${stats.normalRatePercent}%",
                                sub = "주의 ${stats.elevatedCount} · 고혈압 ${elevatedAndHighCount}건",
                                modifier = Modifier.weight(0.95f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatCard(
                                title = "평균 맥박",
                                value = stats.avgPulse?.let { "$it bpm" } ?: "-",
                                sub = "기준: 안정 시 60~100 bpm",
                                modifier = Modifier.weight(1f)
                            )
                            StatCard(
                                title = "맥압(PP) / MAP",
                                value = "${stats.avgPulsePressure} / ${stats.avgMap}",
                                sub = if (stats.avgPulsePressure >= 60) {
                                    "맥압 60 이상 · 혈관 탄성 주의"
                                } else {
                                    "mmHg · 혈류 지표 양호"
                                },
                                modifier = Modifier.weight(1.2f)
                            )
                        }

                        if (stats.morningSurgeDetected) {
                            Surface(
                                color = BpElevatedBg,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BpElevatedFg.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WbSunny,
                                        contentDescription = null,
                                        tint = BpElevatedFg,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "아침 혈압 급상승(Morning Surge) 경향 감지",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = BpElevatedFg
                                        )
                                        Text(
                                            text = "아침 기상 후 평균 수축기 혈압이 저녁 취침 전보다 15mmHg 이상 높게 기록되었습니다. 기상 직후 급격한 활동을 피하고 진료 시 상담해 보세요.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BpElevatedFg
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Trend Chart
            item(key = "chart") {
                BpTrendChart(
                    records = filteredRecords,
                    periodLabel = periodChartLabel
                )
            }

            // Low-latency Quick Tip card
            item(key = "quick_tip") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                Icon(Icons.Filled.Bolt, contentDescription = null, tint = CopperSecondary)
                                Text(
                                    text = "초고속 혈압 관리 한줄 팁",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            OutlinedButton(
                                onClick = viewModel::fetchQuickTip,
                                enabled = !isQuickTipLoading,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("fetch_quick_tip_button")
                            ) {
                                Text(if (isQuickTipLoading) "생성 중..." else "팁 받기")
                            }
                        }
                        if (isQuickTipLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = quickTip ?: "버튼을 누르면 최근 혈압 수치를 바탕으로 즉시 실천할 수 있는 핵심 팁을 생성합니다.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // AI Blood Pressure Deep Analysis Card
            item(key = "ai_analysis_panel") {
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
                        Text(
                            text = "쥐룡 AI 혈압 정밀 분석 ($periodChartLabel)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AnalysisMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedMode == mode,
                                    onClick = { viewModel.selectAnalysisMode(mode) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = when (mode) {
                                                AnalysisMode.STANDARD -> Icons.Filled.AutoAwesome
                                                AnalysisMode.THINKING -> Icons.Filled.Psychology
                                                AnalysisMode.GROUNDED -> Icons.Filled.TravelExplore
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(mode.labelKo) },
                                    modifier = Modifier.testTag("analysis_mode_${mode.id}")
                                )
                            }
                        }
                        Text(
                            text = when (selectedMode) {
                                AnalysisMode.STANDARD -> "선택한 기간의 혈압 추세, 맥압(PP), 위험도를 빠르게 구조화해 요약합니다."
                                AnalysisMode.THINKING -> "고급 추론(High Thinking) 모드로 시간대별 변동성과 생활 패턴을 깊이 분석합니다."
                                AnalysisMode.GROUNDED -> "Google 검색을 통해 최신 혈압 관리 가이드라인과 출처 링크를 함께 제공합니다."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = viewModel::runBloodPressureAnalysis,
                            enabled = filteredRecords.isNotEmpty() && runState !is AnalysisRunState.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("run_ai_analysis_button")
                        ) {
                            if (runState is AnalysisRunState.Loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("AI 분석 진행 중...")
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${selectedMode.labelKo} 시작하기")
                            }
                        }

                        when (val state = runState) {
                            is AnalysisRunState.Loading -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = if (state.mode == AnalysisMode.THINKING) {
                                                "심층 추론 중입니다 (최대 1분 정도 소요될 수 있습니다)..."
                                            } else {
                                                "혈압 패턴을 분석하는 중입니다..."
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = VerdigrisPrimary
                                        )
                                        if (state.partialText.isNotBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = state.partialText,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }

                            is AnalysisRunState.Success -> {
                                val res = state.result
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, VerdigrisPrimary.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "최신 분석 리포트 (${res.mode.labelKo})",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = VerdigrisPrimary
                                            )
                                            BpStatusBadge(category = BpCategory.fromRiskKey(res.riskLevel))
                                        }
                                        Text(
                                            text = res.summary,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = res.advice,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        if (res.citations.isNotEmpty()) {
                                            Text(
                                                text = "참고 출처 (Google 검색)",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                res.citations.take(5).forEach { cite ->
                                                    AssistChip(
                                                        onClick = {
                                                            runCatching {
                                                                context.startActivity(
                                                                    Intent(Intent.ACTION_VIEW, Uri.parse(cite.uri))
                                                                )
                                                            }
                                                        },
                                                        label = { Text(cite.title.take(28)) },
                                                        trailingIcon = {
                                                            Icon(
                                                                Icons.Filled.OpenInNew,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            is AnalysisRunState.Error -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = state.message,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }

                            AnalysisRunState.Idle -> Unit
                        }
                    }
                }
            }

            // Saved AI Analyses
            item(key = "saved_analyses_title") {
                Text(
                    text = "저장된 AI 분석 이력",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            when (val savedState = analysesState) {
                is UiState.Loading -> {
                    item(key = "saved_loading") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                is UiState.Error -> {
                    item(key = "saved_error") {
                        Text(savedState.message, color = MaterialTheme.colorScheme.error)
                    }
                }
                is UiState.Success -> {
                    if (savedState.data.isEmpty()) {
                        item(key = "saved_empty") {
                            Text(
                                text = "아직 저장된 AI 분석 이력이 없습니다.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(savedState.data, key = { it.id }) { item ->
                            SavedAnalysisCard(
                                analysis = item,
                                onDelete = { viewModel.deleteSavedAnalysis(item.id) }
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
private fun StatCard(
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SavedAnalysisCard(
    analysis: BpAiAnalysis,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BpStatusBadge(category = analysis.category)
                    Text(
                        text = "${analysis.recordCount}건 기준 · ${analysis.mode}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_analysis_${analysis.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "분석 기록 삭제",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Text(
                text = analysis.summary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = analysis.advice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
