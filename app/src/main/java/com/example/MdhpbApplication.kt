package com.example

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import com.example.firebase.SafeFirebaseProvider
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

class MdhpbApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installGlobalCrashHandler()
        // Firebase가 없는 환경에서도 예외 없이 안전하게 상태만 확인
        SafeFirebaseProvider.isFirebaseAvailable(this)
    }

    private fun installGlobalCrashHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                // CrashFallbackActivity 자체에서 예외가 발생한 경우 무한 루프 방지
                val inCrashProcess = isCrashProcess()
                if (inCrashProcess) {
                    previousHandler?.uncaughtException(thread, throwable)
                    return@setDefaultUncaughtExceptionHandler
                }

                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stackTrace = sw.toString()

                val deviceHeader = buildString {
                    appendLine("App: MDHPBMEDICINE (${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME})")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message ?: "(no message)"}")
                    appendLine("----------------------------------------")
                    append(stackTrace)
                }

                Log.e(TAG, "Uncaught exception caught by MdhpbApplication:\n$deviceHeader")

                val intent = Intent(applicationContext, CrashFallbackActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(CrashFallbackActivity.EXTRA_EXCEPTION_NAME, throwable.javaClass.name)
                    putExtra(CrashFallbackActivity.EXTRA_EXCEPTION_MESSAGE, throwable.message ?: "상세 메시지 없음")
                    putExtra(CrashFallbackActivity.EXTRA_STACK_TRACE, deviceHeader)
                }
                applicationContext.startActivity(intent)

                Process.killProcess(Process.myPid())
                exitProcess(1)
            } catch (secondary: Throwable) {
                Log.e(TAG, "Failed to launch CrashFallbackActivity", secondary)
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun isCrashProcess(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getProcessName().endsWith(":crash")
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private companion object {
        const val TAG = "MdhpbApplication"
    }
}
