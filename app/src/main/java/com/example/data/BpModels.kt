package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class BpCategory(val labelKo: String, val riskKey: String) {
    LOW("저혈압 범위", "low"),
    NORMAL("정상 범위", "normal"),
    ELEVATED("주의/상승 단계", "elevated"),
    HIGH("높은 혈압 주의", "high");

    companion object {
        fun evaluate(systolic: Int, diastolic: Int): BpCategory = when {
            systolic < 90 || diastolic < 60 -> LOW
            systolic >= 140 || diastolic >= 90 -> HIGH
            systolic >= 120 || diastolic >= 80 -> ELEVATED
            else -> NORMAL
        }

        fun fromRiskKey(raw: String): BpCategory =
            entries.firstOrNull { it.riskKey.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class ClipboardFilterMode(val labelKo: String) {
    ALL("전체 기록 복사"),
    TODAY("오늘 기록만 복사"),
    LATEST("가장 최근 1건만 복사")
}

val MeasureTimeOptions = listOf(
    "아침 기상 후",
    "점심 식후",
    "저녁 취침 전",
    "약 복용 전",
    "약 복용 후",
    "기타"
)

@Keep
@IgnoreExtraProperties
data class BpRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val systolic: Long = 0L,
    val diastolic: Long = 0L,
    val pulse: Long? = null,
    val measureTime: String = "아침 기상 후",
    val memo: String = "",
    val dateKey: String = "",
    val displayTime: String = "",
    val source: String = "manual",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val category: BpCategory
        get() = BpCategory.evaluate(systolic.toInt(), diastolic.toInt())
}

@Keep
@IgnoreExtraProperties
data class BpAiAnalysis(
    @DocumentId val id: String = "",
    val userId: String = "",
    val summary: String = "",
    val riskLevel: String = "normal",
    val advice: String = "",
    val recordCount: Long = 0L,
    val mode: String = "standard",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val category: BpCategory
        get() = BpCategory.fromRiskKey(riskLevel)
}

@Keep
@IgnoreExtraProperties
data class CoachMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class BpStats(
    val count: Int,
    val avgSystolic: Int,
    val avgDiastolic: Int,
    val avgPulse: Int?,
    val maxSystolic: Int,
    val minSystolic: Int,
    val maxDiastolic: Int,
    val minDiastolic: Int,
    val normalCount: Int,
    val elevatedCount: Int,
    val highCount: Int,
    val lowCount: Int
)

fun computeBpStats(records: List<BpRecord>): BpStats? {
    if (records.isEmpty()) return null
    val sysList = records.map { it.systolic.toInt() }
    val diaList = records.map { it.diastolic.toInt() }
    val pulseList = records.mapNotNull { it.pulse?.toInt() }
    return BpStats(
        count = records.size,
        avgSystolic = sysList.average().toInt(),
        avgDiastolic = diaList.average().toInt(),
        avgPulse = if (pulseList.isNotEmpty()) pulseList.average().toInt() else null,
        maxSystolic = sysList.max(),
        minSystolic = sysList.min(),
        maxDiastolic = diaList.max(),
        minDiastolic = diaList.min(),
        normalCount = records.count { it.category == BpCategory.NORMAL },
        elevatedCount = records.count { it.category == BpCategory.ELEVATED },
        highCount = records.count { it.category == BpCategory.HIGH },
        lowCount = records.count { it.category == BpCategory.LOW }
    )
}

fun currentDateKeyAndDisplayTime(): Pair<String, String> {
    val now = Date()
    val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val fullFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return dateFmt.format(now) to fullFmt.format(now)
}

fun formatSingleRecordForClipboard(record: BpRecord): String {
    val pulseText = record.pulse?.let { " / 맥박 ${it}bpm" } ?: ""
    val memoText = if (record.memo.isNotBlank()) " (${record.memo})" else ""
    return "[${record.displayTime} | ${record.measureTime}] 혈압 ${record.systolic}/${record.diastolic} mmHg$pulseText$memoText"
}

fun formatRecordsForClipboard(
    records: List<BpRecord>,
    mode: ClipboardFilterMode,
    todayDateKey: String = currentDateKeyAndDisplayTime().first
): String {
    if (records.isEmpty()) return ""
    val target = when (mode) {
        ClipboardFilterMode.ALL -> records
        ClipboardFilterMode.TODAY -> records.filter { it.dateKey == todayDateKey }
        ClipboardFilterMode.LATEST -> records.take(1)
    }
    if (target.isEmpty()) return ""
    val lines = target.mapIndexed { index, r ->
        "${index + 1}. ${formatSingleRecordForClipboard(r)}"
    }
    return "[혈압 측정 기록]\n" + lines.joinToString("\n")
}
