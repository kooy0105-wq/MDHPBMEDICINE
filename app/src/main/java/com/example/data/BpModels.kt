package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

const val GUEST_USER_ID = "local_guest_user"

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class BpCategory(val labelKo: String, val riskKey: String) {
    LOW("저혈압 범위", "low"),
    NORMAL("정상 혈압", "normal"),
    ELEVATED("주의 혈압", "elevated"),
    STAGE_1("고혈압 1기", "stage_1"),
    STAGE_2("고혈압 2기", "stage_2"),
    CRISIS("고혈압 위기", "crisis");

    companion object {
        // Integrated KSH / ACC-AHA adult reference ranges
        fun evaluate(systolic: Int, diastolic: Int): BpCategory = when {
            systolic > 180 || diastolic > 120 -> CRISIS
            systolic >= 140 || diastolic >= 90 -> STAGE_2
            systolic in 130..139 || diastolic in 80..89 -> STAGE_1
            systolic in 120..129 && diastolic < 80 -> ELEVATED
            systolic < 90 || diastolic < 60 -> LOW
            else -> NORMAL
        }

        fun fromRiskKey(raw: String): BpCategory = when (raw.lowercase(Locale.ROOT)) {
            "low" -> LOW
            "normal" -> NORMAL
            "elevated" -> ELEVATED
            "stage_1" -> STAGE_1
            "stage_2", "high" -> STAGE_2
            "crisis" -> CRISIS
            else -> NORMAL
        }
    }
}

enum class MeasurementArm(val code: String, val labelKo: String) {
    LEFT("LEFT", "왼팔"),
    RIGHT("RIGHT", "오른팔");

    companion object {
        fun fromCode(raw: String?): MeasurementArm =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: LEFT
    }
}

enum class MeasurementPosture(val code: String, val labelKo: String) {
    SITTING("SITTING", "앉아서"),
    LYING("LYING", "누워서");

    companion object {
        fun fromCode(raw: String?): MeasurementPosture =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: SITTING
    }
}

enum class AnalysisPeriod(val days: Int?, val labelKo: String) {
    DAYS_7(7, "7일"),
    DAYS_14(14, "14일"),
    DAYS_30(30, "30일"),
    ALL(null, "전체")
}

enum class ClipboardFilterMode(val labelKo: String) {
    HOSPITAL_REPORT("병원 제출용"),
    ALL("전체"),
    TODAY("오늘만"),
    LATEST("최근 1건")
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
    val arm: String = "LEFT",
    val posture: String = "SITTING",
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

    val pulsePressure: Int
        get() = (systolic - diastolic).toInt().coerceAtLeast(0)

    val meanArterialPressure: Int
        get() = (diastolic + (systolic - diastolic) / 3.0).roundToInt()

    val armEnum: MeasurementArm
        get() = MeasurementArm.fromCode(arm)

    val postureEnum: MeasurementPosture
        get() = MeasurementPosture.fromCode(posture)

    val isPpgEstimate: Boolean
        get() = memo.startsWith(PPG_ESTIMATE_TAG)
}

const val PPG_ESTIMATE_TAG = "[PPG 추정치]"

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
    val avgPulsePressure: Int,
    val avgMap: Int,
    val maxSystolic: Int,
    val minSystolic: Int,
    val maxDiastolic: Int,
    val minDiastolic: Int,
    val normalCount: Int,
    val elevatedCount: Int,
    val stage1Count: Int,
    val stage2Count: Int,
    val crisisCount: Int,
    val lowCount: Int,
    val morningSurgeDetected: Boolean
) {
    val normalRatePercent: Int
        get() = if (count == 0) 0 else (normalCount * 100 / count)
}

fun filterRecordsByPeriod(records: List<BpRecord>, period: AnalysisPeriod): List<BpRecord> {
    val days = period.days ?: return records
    val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -days) }
    val cutoffDateKey = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.time)
    return records.filter { r ->
        if (r.dateKey.length == 10) r.dateKey >= cutoffDateKey else true
    }
}

fun computeBpStats(records: List<BpRecord>): BpStats? {
    if (records.isEmpty()) return null
    val sysList = records.map { it.systolic.toInt() }
    val diaList = records.map { it.diastolic.toInt() }
    val pulseList = records.mapNotNull { it.pulse?.toInt() }

    val morningSys = records.filter { it.measureTime == "아침 기상 후" }.map { it.systolic.toInt() }
    val eveningSys = records.filter { it.measureTime == "저녁 취침 전" }.map { it.systolic.toInt() }
    val morningSurge = morningSys.isNotEmpty() && eveningSys.isNotEmpty() &&
        (morningSys.average() - eveningSys.average() >= 15.0)

    return BpStats(
        count = records.size,
        avgSystolic = sysList.average().roundToInt(),
        avgDiastolic = diaList.average().roundToInt(),
        avgPulse = if (pulseList.isNotEmpty()) pulseList.average().roundToInt() else null,
        avgPulsePressure = records.map { it.pulsePressure }.average().roundToInt(),
        avgMap = records.map { it.meanArterialPressure }.average().roundToInt(),
        maxSystolic = sysList.max(),
        minSystolic = sysList.min(),
        maxDiastolic = diaList.max(),
        minDiastolic = diaList.min(),
        normalCount = records.count { it.category == BpCategory.NORMAL },
        elevatedCount = records.count { it.category == BpCategory.ELEVATED },
        stage1Count = records.count { it.category == BpCategory.STAGE_1 },
        stage2Count = records.count { it.category == BpCategory.STAGE_2 },
        crisisCount = records.count { it.category == BpCategory.CRISIS },
        lowCount = records.count { it.category == BpCategory.LOW },
        morningSurgeDetected = morningSurge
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
    val posText = "${record.armEnum.labelKo}·${record.postureEnum.labelKo}"
    val memoText = if (record.memo.isNotBlank()) " (${record.memo})" else ""
    return "[${record.displayTime} | ${record.measureTime} · $posText] 혈압 ${record.systolic}/${record.diastolic} mmHg$pulseText [${record.category.labelKo}]$memoText"
}

fun formatHospitalReport(records: List<BpRecord>): String {
    if (records.isEmpty()) return ""
    val stats = computeBpStats(records) ?: return ""
    val oldest = records.lastOrNull()?.dateKey?.replace("-", ".") ?: ""
    val newest = records.firstOrNull()?.dateKey?.replace("-", ".") ?: ""
    val highestRec = records.maxByOrNull { it.systolic }
    val lowestRec = records.minByOrNull { it.systolic }
    val pulseAvgText = stats.avgPulse?.let { " (맥박 ${it} bpm)" } ?: ""

    val header = buildString {
        appendLine("[쥐룡 혈압 관리 리포트]")
        appendLine("- 기간: $oldest ~ $newest (총 ${stats.count}회 측정)")
        appendLine("- 평균 혈압: ${stats.avgSystolic} / ${stats.avgDiastolic} mmHg$pulseAvgText")
        if (highestRec != null) {
            appendLine("- 최고 혈압: ${highestRec.systolic} / ${highestRec.diastolic} mmHg (${highestRec.displayTime.take(10)} ${highestRec.measureTime})")
        }
        if (lowestRec != null) {
            appendLine("- 최저 혈압: ${lowestRec.systolic} / ${lowestRec.diastolic} mmHg (${lowestRec.displayTime.take(10)} ${lowestRec.measureTime})")
        }
        appendLine("- 평균 맥압(PP): ${stats.avgPulsePressure} mmHg / 평균동맥압(MAP): ${stats.avgMap} mmHg")
        if (stats.morningSurgeDetected) {
            appendLine("- 참고: 아침 혈압이 저녁 대비 15mmHg 이상 높은 경향 감지")
        }
        appendLine("----------------------------------------")
    }

    val rows = records.take(30).joinToString("\n") { r ->
        val shortDt = if (r.displayTime.length >= 16) r.displayTime.substring(5, 16) else r.displayTime
        val pText = r.pulse?.let { " (맥박 $it)" } ?: ""
        val memoPart = if (r.memo.isNotBlank()) " · ${r.memo}" else ""
        "$shortDt | ${r.systolic}/${r.diastolic}$pText [${r.category.labelKo}] - ${r.measureTime}$memoPart"
    }
    return header + rows
}

fun formatRecordsForClipboard(
    records: List<BpRecord>,
    mode: ClipboardFilterMode,
    todayDateKey: String = currentDateKeyAndDisplayTime().first
): String {
    if (records.isEmpty()) return ""
    if (mode == ClipboardFilterMode.HOSPITAL_REPORT) {
        return formatHospitalReport(records)
    }
    val target = when (mode) {
        ClipboardFilterMode.ALL -> records
        ClipboardFilterMode.TODAY -> records.filter { it.dateKey == todayDateKey }
        ClipboardFilterMode.LATEST -> records.take(1)
        ClipboardFilterMode.HOSPITAL_REPORT -> records
    }
    if (target.isEmpty()) return ""
    val lines = target.mapIndexed { index, r ->
        "${index + 1}. ${formatSingleRecordForClipboard(r)}"
    }
    return "[혈압 측정 기록]\n" + lines.joinToString("\n")
}

fun exportRecordsToJson(records: List<BpRecord>): String {
    val root = JSONObject()
    root.put("app", "MDHPBMEDICINE")
    root.put("version", 1)
    root.put("exportedAt", currentDateKeyAndDisplayTime().second)
    val arr = JSONArray()
    records.forEach { rec ->
        val item = JSONObject().apply {
            put("systolic", rec.systolic)
            put("diastolic", rec.diastolic)
            rec.pulse?.let { put("pulse", it) }
            put("arm", rec.arm)
            put("posture", rec.posture)
            put("measureTime", rec.measureTime)
            put("memo", rec.memo)
            put("dateKey", rec.dateKey)
            put("displayTime", rec.displayTime)
            put("source", rec.source)
        }
        arr.put(item)
    }
    root.put("records", arr)
    return root.toString(2)
}

fun parseRecordsFromBackupJson(jsonText: String): Result<List<BpRecord>> = runCatching {
    val trimmed = jsonText.trim()
    val arr = if (trimmed.startsWith("[")) {
        JSONArray(trimmed)
    } else {
        JSONObject(trimmed).getJSONArray("records")
    }
    val (fallbackDate, fallbackDisplay) = currentDateKeyAndDisplayTime()
    val parsed = mutableListOf<BpRecord>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val sys = o.optInt("systolic", 0)
        val dia = o.optInt("diastolic", 0)
        if (sys !in 40..300 || dia !in 20..200 || sys <= dia) continue
        val pulse = if (o.has("pulse") && !o.isNull("pulse")) {
            o.optInt("pulse", 0).takeIf { it in 30..250 }?.toLong()
        } else null
        val measureTime = o.optString("measureTime", "기타")
            .takeIf { it in MeasureTimeOptions } ?: "기타"
        val arm = MeasurementArm.fromCode(o.optString("arm", "LEFT")).code
        val posture = MeasurementPosture.fromCode(o.optString("posture", "SITTING")).code
        val source = o.optString("source", "manual")
            .takeIf { it in listOf("manual", "camera", "photo") } ?: "manual"
        val dateKey = o.optString("dateKey", fallbackDate).takeIf { it.length == 10 } ?: fallbackDate
        val displayTime = o.optString("displayTime", fallbackDisplay).ifBlank { fallbackDisplay }.take(25)
        parsed.add(
            BpRecord(
                systolic = sys.toLong(),
                diastolic = dia.toLong(),
                pulse = pulse,
                arm = arm,
                posture = posture,
                measureTime = measureTime,
                memo = o.optString("memo", "").take(200),
                dateKey = dateKey,
                displayTime = displayTime,
                source = source
            )
        )
    }
    parsed
}
