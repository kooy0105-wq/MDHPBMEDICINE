package com.example.data

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

import com.example.ppg.PpgCalibration

private const val PREFS_NAME = "mdhpb_local_store_v1"
private const val KEY_GUEST_MODE = "guest_mode_enabled"
private const val KEY_RECORDS = "local_bp_records_json"
private const val KEY_ANALYSES = "local_ai_analyses_json"
private const val KEY_CHATS = "local_chat_messages_json"
private const val KEY_PPG_CAL_SYS = "ppg_cal_sys"
private const val KEY_PPG_CAL_DIA = "ppg_cal_dia"
private const val KEY_PPG_CAL_PULSE = "ppg_cal_pulse"
private const val TAG = "LocalBpStore"

class LocalBpStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<BpRecord>> = _records.asStateFlow()

    private val _analyses = MutableStateFlow(loadAnalyses())
    val analyses: StateFlow<List<BpAiAnalysis>> = _analyses.asStateFlow()

    private val _chatMessages = MutableStateFlow(loadChatMessages())
    val chatMessages: StateFlow<List<CoachMessage>> = _chatMessages.asStateFlow()

    fun isGuestModeEnabled(): Boolean = prefs.getBoolean(KEY_GUEST_MODE, false)

    fun setGuestModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GUEST_MODE, enabled).apply()
    }

    fun getPpgCalibration(): PpgCalibration {
        val sys = prefs.getInt(KEY_PPG_CAL_SYS, 120).coerceIn(70, 220)
        val dia = prefs.getInt(KEY_PPG_CAL_DIA, 80).coerceIn(40, 140)
        val pulse = prefs.getInt(KEY_PPG_CAL_PULSE, 72).coerceIn(40, 150)
        return PpgCalibration(
            refSystolic = sys,
            refDiastolic = minOf(dia, sys - 10),
            refPulse = pulse
        )
    }

    fun savePpgCalibration(calibration: PpgCalibration) {
        prefs.edit()
            .putInt(KEY_PPG_CAL_SYS, calibration.refSystolic)
            .putInt(KEY_PPG_CAL_DIA, calibration.refDiastolic)
            .putInt(KEY_PPG_CAL_PULSE, calibration.refPulse)
            .apply()
    }

    fun addRecord(
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        arm: String,
        posture: String,
        measureTime: String,
        memo: String,
        source: String,
        dateKeyOverride: String? = null,
        displayTimeOverride: String? = null
    ): BpRecord {
        val (defaultDate, defaultDisplay) = currentDateKeyAndDisplayTime()
        val nowTs = Timestamp(Date())
        val record = BpRecord(
            id = "local_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
            userId = GUEST_USER_ID,
            systolic = systolic.toLong(),
            diastolic = diastolic.toLong(),
            pulse = pulse?.toLong(),
            arm = arm,
            posture = posture,
            measureTime = measureTime,
            memo = memo.trim().take(200),
            dateKey = dateKeyOverride?.takeIf { it.length == 10 } ?: defaultDate,
            displayTime = displayTimeOverride?.ifBlank { defaultDisplay }?.take(25) ?: defaultDisplay,
            source = source,
            createdAt = nowTs,
            updatedAt = nowTs
        )
        val updated = listOf(record) + _records.value
        saveRecords(updated)
        return record
    }

    fun cacheCloudRecords(cloudRecords: List<BpRecord>) {
        // Persist a local-first mirror snapshot for offline safety
        if (cloudRecords.isNotEmpty()) {
            saveRecords(cloudRecords, updateFlow = false)
        }
    }

    fun deleteRecord(recordId: String) {
        val updated = _records.value.filterNot { it.id == recordId }
        saveRecords(updated)
    }

    fun clearAllRecords() {
        saveRecords(emptyList())
    }

    fun addAnalysis(
        summary: String,
        riskLevel: String,
        advice: String,
        recordCount: Int,
        mode: String
    ) {
        val item = BpAiAnalysis(
            id = "an_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
            userId = GUEST_USER_ID,
            summary = summary.trim().take(500),
            riskLevel = riskLevel,
            advice = advice.trim().take(4000),
            recordCount = recordCount.toLong(),
            mode = mode,
            createdAt = Timestamp(Date())
        )
        val updated = listOf(item) + _analyses.value
        saveAnalyses(updated)
    }

    fun deleteAnalysis(analysisId: String) {
        saveAnalyses(_analyses.value.filterNot { it.id == analysisId })
    }

    fun addChatMessage(role: String, text: String) {
        val item = CoachMessage(
            id = "msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
            userId = GUEST_USER_ID,
            role = if (role == "model") "model" else "user",
            text = text.trim().take(8000),
            createdAt = Timestamp(Date())
        )
        saveChatMessages(_chatMessages.value + item)
    }

    fun clearChatMessages() {
        saveChatMessages(emptyList())
    }

    private fun saveRecords(list: List<BpRecord>, updateFlow: Boolean = true) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("userId", r.userId)
                    put("systolic", r.systolic)
                    put("diastolic", r.diastolic)
                    r.pulse?.let { put("pulse", it) }
                    put("arm", r.arm)
                    put("posture", r.posture)
                    put("measureTime", r.measureTime)
                    put("memo", r.memo)
                    put("dateKey", r.dateKey)
                    put("displayTime", r.displayTime)
                    put("source", r.source)
                    put("createdAtSec", r.createdAt?.seconds ?: (System.currentTimeMillis() / 1000))
                }
            )
        }
        prefs.edit().putString(KEY_RECORDS, arr.toString()).apply()
        if (updateFlow) _records.value = list
    }

    private fun loadRecords(): List<BpRecord> = runCatching {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        val arr = JSONArray(raw)
        val result = mutableListOf<BpRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ts = Timestamp(o.optLong("createdAtSec", System.currentTimeMillis() / 1000), 0)
            result.add(
                BpRecord(
                    id = o.optString("id", "local_$i"),
                    userId = o.optString("userId", GUEST_USER_ID),
                    systolic = o.optLong("systolic", 120L),
                    diastolic = o.optLong("diastolic", 80L),
                    pulse = if (o.has("pulse") && !o.isNull("pulse")) o.optLong("pulse") else null,
                    arm = o.optString("arm", "LEFT"),
                    posture = o.optString("posture", "SITTING"),
                    measureTime = o.optString("measureTime", "아침 기상 후"),
                    memo = o.optString("memo", ""),
                    dateKey = o.optString("dateKey", ""),
                    displayTime = o.optString("displayTime", ""),
                    source = o.optString("source", "manual"),
                    createdAt = ts,
                    updatedAt = ts
                )
            )
        }
        result.sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
    }.onFailure { Log.w(TAG, "Failed loading local records", it) }.getOrDefault(emptyList())

    private fun saveAnalyses(list: List<BpAiAnalysis>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("userId", a.userId)
                    put("summary", a.summary)
                    put("riskLevel", a.riskLevel)
                    put("advice", a.advice)
                    put("recordCount", a.recordCount)
                    put("mode", a.mode)
                    put("createdAtSec", a.createdAt?.seconds ?: (System.currentTimeMillis() / 1000))
                }
            )
        }
        prefs.edit().putString(KEY_ANALYSES, arr.toString()).apply()
        _analyses.value = list
    }

    private fun loadAnalyses(): List<BpAiAnalysis> = runCatching {
        val raw = prefs.getString(KEY_ANALYSES, null) ?: return emptyList()
        val arr = JSONArray(raw)
        val result = mutableListOf<BpAiAnalysis>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ts = Timestamp(o.optLong("createdAtSec", System.currentTimeMillis() / 1000), 0)
            result.add(
                BpAiAnalysis(
                    id = o.optString("id", "an_$i"),
                    userId = o.optString("userId", GUEST_USER_ID),
                    summary = o.optString("summary", ""),
                    riskLevel = o.optString("riskLevel", "normal"),
                    advice = o.optString("advice", ""),
                    recordCount = o.optLong("recordCount", 1L),
                    mode = o.optString("mode", "standard"),
                    createdAt = ts
                )
            )
        }
        result.sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
    }.onFailure { Log.w(TAG, "Failed loading local analyses", it) }.getOrDefault(emptyList())

    private fun saveChatMessages(list: List<CoachMessage>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("userId", m.userId)
                    put("role", m.role)
                    put("text", m.text)
                    put("createdAtSec", m.createdAt?.seconds ?: (System.currentTimeMillis() / 1000))
                }
            )
        }
        prefs.edit().putString(KEY_CHATS, arr.toString()).apply()
        _chatMessages.value = list
    }

    private fun loadChatMessages(): List<CoachMessage> = runCatching {
        val raw = prefs.getString(KEY_CHATS, null) ?: return emptyList()
        val arr = JSONArray(raw)
        val result = mutableListOf<CoachMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ts = Timestamp(o.optLong("createdAtSec", System.currentTimeMillis() / 1000), 0)
            result.add(
                CoachMessage(
                    id = o.optString("id", "msg_$i"),
                    userId = o.optString("userId", GUEST_USER_ID),
                    role = o.optString("role", "user"),
                    text = o.optString("text", ""),
                    createdAt = ts
                )
            )
        }
        result.sortedBy { it.createdAt ?: Timestamp(0, 0) }
    }.onFailure { Log.w(TAG, "Failed loading local chat messages", it) }.getOrDefault(emptyList())
}
