package com.example.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * google-services.json이 없거나 Firebase 설정이 불완전한 빌드에서도
 * 앱 시작 시 IllegalStateException으로 즉시 종료되지 않도록 보호하는 안전 래퍼.
 */
object SafeFirebaseProvider {
    private const val TAG = "SafeFirebaseProvider"

    fun isFirebaseAvailable(context: Context): Boolean {
        val appContext = context.applicationContext
        return try {
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                true
            } else {
                runCatching { FirebaseApp.initializeApp(appContext) }.getOrNull() != null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Firebase 초기화 불가 - 오프라인 로컬 모드로 동작합니다: ${t.message}")
            false
        }
    }

    fun getAuthOrNull(context: Context): FirebaseAuth? {
        if (!isFirebaseAvailable(context)) return null
        return try {
            FirebaseAuth.getInstance()
        } catch (t: Throwable) {
            Log.w(TAG, "FirebaseAuth 획득 실패: ${t.message}")
            null
        }
    }

    fun getFirestoreOrNull(context: Context): FirebaseFirestore? {
        if (!isFirebaseAvailable(context)) return null
        return try {
            val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
            if (databaseId.isBlank()) {
                Log.w(TAG, "firestore_database_id가 비어 있어 Firestore를 비활성화합니다.")
                null
            } else {
                FirebaseFirestore.getInstance(databaseId)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FirebaseFirestore 획득 실패: ${t.message}")
            null
        }
    }
}
