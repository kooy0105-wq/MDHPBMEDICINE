package com.example.data

import android.content.Context
import com.example.firebase.OperationType
import com.example.firebase.SafeFirebaseProvider
import com.example.firebase.handleFirestoreError
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.tasks.await

class BpRepository(
    private val db: FirebaseFirestore?,
    private val localStore: LocalBpStore,
    private val isGuestMode: Boolean,
    private val auth: FirebaseAuth? = null
) {
    constructor(context: Context, isGuestMode: Boolean) : this(
        db = if (isGuestMode) null else SafeFirebaseProvider.getFirestoreOrNull(context),
        localStore = LocalBpStore(context.applicationContext),
        isGuestMode = isGuestMode,
        auth = if (isGuestMode) null else SafeFirebaseProvider.getAuthOrNull(context)
    )

    private val useLocalOnly: Boolean
        get() = isGuestMode || db == null || auth == null

    fun getPpgCalibration(): com.example.ppg.PpgCalibration = localStore.getPpgCalibration()

    fun savePpgCalibration(calibration: com.example.ppg.PpgCalibration) {
        localStore.savePpgCalibration(calibration)
    }

    private fun requireCloudUserId(): String {
        return auth?.currentUser?.uid
            ?: throw IllegalStateException("Google 로그인 후 클라우드 동기화를 이용할 수 있습니다.")
    }

    fun observeRecords(userId: String): Flow<List<BpRecord>> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            return localStore.records
        }
        return flow {
            val uid = requireCloudUserId()
            check(uid == userId) { "사용자 세션이 변경되었습니다." }
            val path = "users/$uid/bp_records"
            emitAll(
                cloudDb.collection("users").document(uid).collection("bp_records")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            BpRecord::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .onEach { list -> localStore.cacheCloudRecords(list) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null && cloudAuth.currentUser?.uid == uid) {
                            handleFirestoreError(ex, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun addRecord(
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        arm: String = "LEFT",
        posture: String = "SITTING",
        measureTime: String,
        memo: String,
        source: String = "manual",
        dateKeyOverride: String? = null,
        displayTimeOverride: String? = null
    ): Result<Unit> {
        val safeArm = MeasurementArm.fromCode(arm).code
        val safePosture = MeasurementPosture.fromCode(posture).code
        val safeMeasureTime = if (measureTime in MeasureTimeOptions) measureTime else "기타"
        val safeSource = if (source in listOf("manual", "camera", "photo")) source else "manual"
        val trimmedMemo = memo.trim().take(200)

        try {
            require(systolic in 40..300) { "수축기 혈압은 40~300 mmHg 범위여야 합니다." }
            require(diastolic in 20..200) { "이완기 혈압은 20~200 mmHg 범위여야 합니다." }
            require(systolic > diastolic) { "수축기 혈압은 이완기 혈압보다 높아야 합니다." }
            if (pulse != null) {
                require(pulse in 30..250) { "맥박은 30~250 bpm 범위여야 합니다." }
            }
        } catch (e: IllegalArgumentException) {
            return Result.failure(e)
        }

        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.addRecord(
                systolic = systolic,
                diastolic = diastolic,
                pulse = pulse,
                arm = safeArm,
                posture = safePosture,
                measureTime = safeMeasureTime,
                memo = trimmedMemo,
                source = safeSource,
                dateKeyOverride = dateKeyOverride,
                displayTimeOverride = displayTimeOverride
            )
            return Result.success(Unit)
        }

        var docPath = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/bp_records"
        return try {
            val uid = requireCloudUserId()
            val (defaultDateKey, defaultDisplayTime) = currentDateKeyAndDisplayTime()
            val dateKey = dateKeyOverride?.takeIf { it.length == 10 } ?: defaultDateKey
            val displayTime = displayTimeOverride?.ifBlank { defaultDisplayTime }?.take(25) ?: defaultDisplayTime

            val docRef = cloudDb.collection("users").document(uid).collection("bp_records").document()
            docPath = docRef.path

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "systolic" to systolic.toLong(),
                "diastolic" to diastolic.toLong(),
                "arm" to safeArm,
                "posture" to safePosture,
                "measureTime" to safeMeasureTime,
                "memo" to trimmedMemo,
                "dateKey" to dateKey,
                "displayTime" to displayTime,
                "source" to safeSource,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (pulse != null) {
                payload["pulse"] = pulse.toLong()
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun importRecords(records: List<BpRecord>): Result<Int> {
        var imported = 0
        for (rec in records.reversed()) {
            val res = addRecord(
                systolic = rec.systolic.toInt(),
                diastolic = rec.diastolic.toInt(),
                pulse = rec.pulse?.toInt(),
                arm = rec.arm,
                posture = rec.posture,
                measureTime = rec.measureTime,
                memo = rec.memo,
                source = rec.source,
                dateKeyOverride = rec.dateKey,
                displayTimeOverride = rec.displayTime
            )
            if (res.isSuccess) imported++
        }
        return Result.success(imported)
    }

    suspend fun deleteRecord(recordId: String): Result<Unit> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.deleteRecord(recordId)
            return Result.success(Unit)
        }
        var docPath = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/bp_records/$recordId"
        return try {
            val uid = requireCloudUserId()
            require(recordId.isNotBlank()) { "삭제할 기록 ID가 비어 있습니다." }
            val docRef = cloudDb.collection("users").document(uid)
                .collection("bp_records").document(recordId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAllRecords(recordIds: List<String>): Result<Unit> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.clearAllRecords()
            return Result.success(Unit)
        }
        var path = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/bp_records"
        return try {
            val uid = requireCloudUserId()
            path = "users/$uid/bp_records"
            val col = cloudDb.collection("users").document(uid).collection("bp_records")
            recordIds.filter { it.isNotBlank() }.chunked(400).forEach { chunk ->
                val batch = cloudDb.batch()
                chunk.forEach { id -> batch.delete(col.document(id)) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeAnalyses(userId: String): Flow<List<BpAiAnalysis>> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            return localStore.analyses
        }
        return flow {
            val uid = requireCloudUserId()
            check(uid == userId) { "사용자 세션이 변경되었습니다." }
            val path = "users/$uid/ai_analyses"
            emitAll(
                cloudDb.collection("users").document(uid).collection("ai_analyses")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            BpAiAnalysis::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null && cloudAuth.currentUser?.uid == uid) {
                            handleFirestoreError(ex, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun saveAnalysis(
        summary: String,
        riskLevel: String,
        advice: String,
        recordCount: Int,
        mode: String
    ): Result<Unit> {
        val allowedRisk = listOf("low", "normal", "elevated", "stage_1", "stage_2", "crisis", "high")
        val safeRisk = if (riskLevel in allowedRisk) riskLevel else "normal"
        val safeMode = if (mode in listOf("standard", "thinking", "grounded")) mode else "standard"
        val safeSummary = summary.trim().ifBlank { "혈압 데이터 분석 완료" }.take(500)
        val safeAdvice = advice.trim().ifBlank { "규칙적인 측정을 이어가세요." }.take(4000)
        val safeCount = recordCount.coerceIn(1, 10000)

        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.addAnalysis(safeSummary, safeRisk, safeAdvice, safeCount, safeMode)
            return Result.success(Unit)
        }

        var docPath = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/ai_analyses"
        return try {
            val uid = requireCloudUserId()
            val docRef = cloudDb.collection("users").document(uid).collection("ai_analyses").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "summary" to safeSummary,
                    "riskLevel" to safeRisk,
                    "advice" to safeAdvice,
                    "recordCount" to safeCount.toLong(),
                    "mode" to safeMode,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAnalysis(analysisId: String): Result<Unit> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.deleteAnalysis(analysisId)
            return Result.success(Unit)
        }
        var docPath = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/ai_analyses/$analysisId"
        return try {
            val uid = requireCloudUserId()
            require(analysisId.isNotBlank())
            val docRef = cloudDb.collection("users").document(uid)
                .collection("ai_analyses").document(analysisId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeChatMessages(userId: String): Flow<List<CoachMessage>> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            return localStore.chatMessages
        }
        return flow {
            val uid = requireCloudUserId()
            check(uid == userId) { "사용자 세션이 변경되었습니다." }
            val path = "users/$uid/chat_messages"
            emitAll(
                cloudDb.collection("users").document(uid).collection("chat_messages")
                    .orderBy("createdAt", Query.Direction.ASCENDING)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            CoachMessage::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null && cloudAuth.currentUser?.uid == uid) {
                            handleFirestoreError(ex, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun addChatMessage(role: String, text: String): Result<Unit> {
        val safeRole = if (role == "model") "model" else "user"
        val safeText = text.trim().take(8000)
        if (safeText.isEmpty()) return Result.failure(IllegalArgumentException("메시지 내용이 비어 있습니다."))

        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.addChatMessage(safeRole, safeText)
            return Result.success(Unit)
        }

        var docPath = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            val uid = requireCloudUserId()
            val docRef = cloudDb.collection("users").document(uid).collection("chat_messages").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "role" to safeRole,
                    "text" to safeText,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearChatMessages(messageIds: List<String>): Result<Unit> {
        val cloudDb = db
        val cloudAuth = auth
        if (useLocalOnly || cloudDb == null || cloudAuth == null) {
            localStore.clearChatMessages()
            return Result.success(Unit)
        }
        var path = "users/${cloudAuth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            val uid = requireCloudUserId()
            path = "users/$uid/chat_messages"
            val col = cloudDb.collection("users").document(uid).collection("chat_messages")
            messageIds.filter { it.isNotBlank() }.chunked(400).forEach { chunk ->
                val batch = cloudDb.batch()
                chunk.forEach { id -> batch.delete(col.document(id)) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
