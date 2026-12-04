package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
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
import kotlinx.coroutines.tasks.await

class BpRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Google 로그인 후 이용할 수 있습니다.")
    }

    fun observeRecords(userId: String): Flow<List<BpRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "사용자 세션이 변경되었습니다." }
        val path = "users/$uid/bp_records"
        emitAll(
            db.collection("users").document(uid).collection("bp_records")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BpRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addRecord(
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        measureTime: String,
        memo: String,
        source: String = "manual"
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bp_records"
        return try {
            val uid = requireUserId()
            require(systolic in 40..300) { "수축기 혈압은 40~300 mmHg 범위여야 합니다." }
            require(diastolic in 20..200) { "이완기 혈압은 20~200 mmHg 범위여야 합니다." }
            if (pulse != null) {
                require(pulse in 30..250) { "맥박은 30~250 bpm 범위여야 합니다." }
            }
            val safeMeasureTime = if (measureTime in MeasureTimeOptions) measureTime else "기타"
            val safeSource = if (source in listOf("manual", "camera", "photo")) source else "manual"
            val trimmedMemo = memo.trim().take(200)
            val (dateKey, displayTime) = currentDateKeyAndDisplayTime()

            val docRef = db.collection("users").document(uid).collection("bp_records").document()
            docPath = docRef.path

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "systolic" to systolic.toLong(),
                "diastolic" to diastolic.toLong(),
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

    suspend fun deleteRecord(recordId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bp_records/$recordId"
        return try {
            val uid = requireUserId()
            require(recordId.isNotBlank()) { "삭제할 기록 ID가 비어 있습니다." }
            val docRef = db.collection("users").document(uid)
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bp_records"
        return try {
            val uid = requireUserId()
            path = "users/$uid/bp_records"
            val col = db.collection("users").document(uid).collection("bp_records")
            recordIds.filter { it.isNotBlank() }.chunked(400).forEach { chunk ->
                val batch = db.batch()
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

    fun observeAnalyses(userId: String): Flow<List<BpAiAnalysis>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "사용자 세션이 변경되었습니다." }
        val path = "users/$uid/ai_analyses"
        emitAll(
            db.collection("users").document(uid).collection("ai_analyses")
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
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveAnalysis(
        summary: String,
        riskLevel: String,
        advice: String,
        recordCount: Int,
        mode: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/ai_analyses"
        return try {
            val uid = requireUserId()
            val safeRisk = if (riskLevel in listOf("low", "normal", "elevated", "high")) riskLevel else "normal"
            val safeMode = if (mode in listOf("standard", "thinking", "grounded")) mode else "standard"
            val safeSummary = summary.trim().ifBlank { "혈압 데이터 분석 완료" }.take(500)
            val safeAdvice = advice.trim().ifBlank { "규칙적인 측정을 이어가세요." }.take(4000)
            val safeCount = recordCount.coerceIn(1, 10000).toLong()

            val docRef = db.collection("users").document(uid).collection("ai_analyses").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "summary" to safeSummary,
                    "riskLevel" to safeRisk,
                    "advice" to safeAdvice,
                    "recordCount" to safeCount,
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
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/ai_analyses/$analysisId"
        return try {
            val uid = requireUserId()
            require(analysisId.isNotBlank())
            val docRef = db.collection("users").document(uid)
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

    fun observeChatMessages(userId: String): Flow<List<CoachMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "사용자 세션이 변경되었습니다." }
        val path = "users/$uid/chat_messages"
        emitAll(
            db.collection("users").document(uid).collection("chat_messages")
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
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addChatMessage(role: String, text: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            val uid = requireUserId()
            val safeRole = if (role == "model") "model" else "user"
            val safeText = text.trim().take(8000)
            require(safeText.isNotEmpty()) { "메시지 내용이 비어 있습니다." }

            val docRef = db.collection("users").document(uid).collection("chat_messages").document()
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
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            val uid = requireUserId()
            path = "users/$uid/chat_messages"
            val col = db.collection("users").document(uid).collection("chat_messages")
            messageIds.filter { it.isNotBlank() }.chunked(400).forEach { chunk ->
                val batch = db.batch()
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
