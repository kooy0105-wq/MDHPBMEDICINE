package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiRepository"

private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val LITE_MODEL = "gemini-3.5-flash-lite"
private const val IMAGE_MODEL = "gemini-nano-banana-2.1"

enum class AnalysisMode(val id: String, val labelKo: String, val subtitleKo: String) {
    STANDARD("standard", "표준 분석", "빠른 추세 요약"),
    THINKING("thinking", "심층 추론", "고급 사고 분석"),
    GROUNDED("grounded", "의학 검색", "Google 검색 기반")
}

enum class StudioAspectRatio(val label: String, val ratio: AspectRatio) {
    R_1_1("1:1", AspectRatio.SQUARE_1x1),
    R_2_3("2:3", AspectRatio.PORTRAIT_2x3),
    R_3_2("3:2", AspectRatio.LANDSCAPE_3x2),
    R_3_4("3:4", AspectRatio.PORTRAIT_3x4),
    R_4_3("4:3", AspectRatio.LANDSCAPE_4x3),
    R_9_16("9:16", AspectRatio.PORTRAIT_9x16),
    R_16_9("16:9", AspectRatio.LANDSCAPE_16x9),
    R_21_9("21:9", AspectRatio.LANDSCAPE_21x9)
}

data class ExtractedBpReading(
    val systolic: Int?,
    val diastolic: Int?,
    val pulse: Int?,
    val confidence: String,
    val notes: String
)

data class GroundedCitation(
    val title: String,
    val uri: String
)

data class AnalysisResult(
    val summary: String,
    val riskLevel: String,
    val advice: String,
    val citations: List<GroundedCitation>,
    val mode: AnalysisMode
)

class AiRepository {

    private fun ensureFirebaseAiReady() {
        val apps = runCatching { com.google.firebase.FirebaseApp.getApps(com.google.firebase.FirebaseApp.getInstance().applicationContext) }
            .getOrNull()
        if (apps.isNullOrEmpty()) {
            throw IllegalStateException("Firebase AI 설정(google-services.json)이 없는 빌드입니다. AI 기능 외의 혈압 기록·차트·백업은 정상 이용할 수 있습니다.")
        }
    }

    private val ocrSchema = Schema.obj(
        mapOf(
            "systolic" to Schema.integer("수축기(최고) 혈압 수치 (mmHg), 인식 불가 시 0"),
            "diastolic" to Schema.integer("이완기(최저) 혈압 수치 (mmHg), 인식 불가 시 0"),
            "pulse" to Schema.integer("맥박 수치 (bpm), 인식 불가 시 0"),
            "confidence" to Schema.enumeration(listOf("high", "medium", "low"), "인식 신뢰도"),
            "notes" to Schema.string("사진에서 확인된 혈압계 화면 상태 또는 안내 문구 (한국어)")
        )
    )

    private val analysisSchema = Schema.obj(
        mapOf(
            "summary" to Schema.string("혈압 기록 전반에 대한 한두 문장 핵심 요약 (한국어)"),
            "riskLevel" to Schema.enumeration(
                listOf("low", "normal", "elevated", "stage_1", "stage_2", "crisis"),
                "대한고혈압학회/AHA 기준 참고 구간"
            ),
            "advice" to Schema.string("아침 혈압 변동성, 맥압(PP)·평균동맥압(MAP), DASH 식단·유산소 운동 팁 및 의료진 상담 안내를 포함한 상세 분석 (한국어)")
        )
    )

    private fun createOcrModel(modelName: String, thinkingLevel: ThinkingLevel): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { this.thinkingLevel = thinkingLevel }
                responseMimeType = "application/json"
                responseSchema = ocrSchema
            }
        )
    }

    private fun createQuickTipModel(): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = LITE_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun createStandardAnalysisModel(): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                responseMimeType = "application/json"
                responseSchema = analysisSchema
            }
        )
    }

    private fun createHighThinkingAnalysisModel(): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            // No maxOutputTokens cap when using ThinkingLevel.HIGH so thinking + final answer never truncate
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.HIGH }
            }
        )
    }

    private fun createGroundedAnalysisModel(): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            tools = listOf(Tool.googleSearch())
        )
    }

    private fun createCoachModel(recordsContext: String): GenerativeModel {
        ensureFirebaseAiReady()
        return Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = content {
                text(
                    """
                    당신은 '쥐룡(MDHPBMEDICINE)' 혈압 관리 앱의 친절하고 신뢰감 있는 AI 건강 코치입니다.
                    항상 한국어로 간결하고 실용적으로 답변하세요.
                    규칙:
                    1. 제공된 사용자의 최근 혈압 기록을 참고하여 맞춤형 생활 습관(식단, 수면, 올바른 측정 자세, 운동 등)을 조언합니다.
                    2. 의학적 진단이나 약물 처방·변경 지시는 절대 하지 않으며, 수치가 지속적으로 높거나 어지럼증·흉통 등 이상 증상이 있을 경우 반드시 의료진과 상담하도록 안내합니다.
                    3. 따뜻하지만 과장되지 않은 어조를 유지하세요.

                    [사용자 최근 혈압 기록 요약]
                    $recordsContext
                    """.trimIndent()
                )
            }
        )
    }

    private fun isTransientError(e: Throwable): Boolean =
        e is ServerException ||
            e is TimeoutCancellationException ||
            (e is FirebaseAIException && (e.message?.contains("503") == true || e.message?.contains("unavailable", ignoreCase = true) == true))

    suspend fun extractBpFromPhoto(bitmap: Bitmap): Result<ExtractedBpReading> {
        val promptContent = content {
            image(bitmap)
            text(
                """
                이 사진은 혈압계 화면 또는 혈압 기록 메모입니다.
                수축기(최고) 혈압(SYS), 이완기(최저) 혈압(DIA), 맥박(PULSE/BPM) 숫자를 정확히 판독해 JSON으로 반환하세요.
                혈압계 숫자가 보이지 않거나 흐려서 판독이 불가능한 항목은 0으로 설정하고, notes에 한국어로 이유를 설명하세요.
                """.trimIndent()
            )
        }

        return try {
            val rawJson = try {
                streamToText(
                    model = createOcrModel(PRIMARY_MODEL, ThinkingLevel.LOW),
                    input = promptContent,
                    timeoutMs = 60_000L
                )
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    Log.w(TAG, "Primary OCR timed out; failing over to $LITE_MODEL")
                    streamToText(
                        model = createOcrModel(LITE_MODEL, ThinkingLevel.MINIMAL),
                        input = promptContent,
                        timeoutMs = 45_000L
                    )
                } else {
                    throw e
                }
            } catch (e: Exception) {
                if (isTransientError(e)) {
                    Log.w(TAG, "Primary OCR transient failure (${e.javaClass.simpleName}); failing over to $LITE_MODEL")
                    streamToText(
                        model = createOcrModel(LITE_MODEL, ThinkingLevel.MINIMAL),
                        input = promptContent,
                        timeoutMs = 45_000L
                    )
                } else {
                    throw e
                }
            }

            val obj = JSONObject(extractJsonObject(rawJson))
            val rawSys = obj.optInt("systolic", 0)
            val rawDia = obj.optInt("diastolic", 0)
            val sys = rawSys.takeIf { it in 50..280 }
            val dia = rawDia.takeIf { it in 30..180 }
            val pulse = obj.optInt("pulse", 0).takeIf { it in 30..240 }
            val confidence = obj.optString("confidence", "low")
            val baseNotes = obj.optString("notes", "사진 판독을 완료했습니다.")
            val notes = if (sys != null && dia != null && sys <= dia) {
                "$baseNotes (주의: 수축기 수치가 이완기보다 낮게 판독되었습니다. 아래 '수축기↔이완기 교정' 버튼으로 확인해 주세요.)"
            } else {
                baseNotes
            }
            Result.success(
                ExtractedBpReading(
                    systolic = sys,
                    diastolic = dia,
                    pulse = pulse,
                    confidence = confidence,
                    notes = notes
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            Result.failure(Exception("AI 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract BP from photo", e)
            Result.failure(Exception(e.localizedMessage ?: "혈압계 사진 분석 중 오류가 발생했습니다."))
        }
    }

    suspend fun generateQuickTip(latest: BpRecord?): Result<String> {
        val contextLine = if (latest != null) {
            "최근 측정: ${latest.systolic}/${latest.diastolic} mmHg" +
                (latest.pulse?.let { ", 맥박 ${it}bpm" } ?: "") +
                " (${latest.measureTime}, ${latest.category.labelKo})"
        } else {
            "아직 등록된 혈압 기록이 없습니다."
        }
        val prompt = """
            $contextLine
            위 상태를 참고해 지금 실천할 수 있는 혈압 관리 핵심 팁을 친절한 한국어 2문장 이내로 알려주세요. 의학적 진단 표현은 피하세요.
        """.trimIndent()
        return try {
            val text = withTimeout(25_000L) {
                val sb = StringBuilder()
                createQuickTipModel().generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            if (text.isBlank()) Result.failure(Exception("팁을 생성하지 못했습니다."))
            else Result.success(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Quick tip failed", e)
            Result.failure(Exception(e.localizedMessage ?: "빠른 팁 생성에 실패했습니다."))
        }
    }

    suspend fun analyzeBloodPressure(
        records: List<BpRecord>,
        mode: AnalysisMode,
        onStreamProgress: (String) -> Unit = {}
    ): Result<AnalysisResult> {
        if (records.isEmpty()) {
            return Result.failure(Exception("분석할 혈압 기록이 없습니다. 먼저 1건 이상 기록해 주세요."))
        }

        val stats = computeBpStats(records)
        val recentLines = records.take(20).mapIndexed { idx, r ->
            val p = r.pulse?.let { ", 맥박 ${it}bpm" } ?: ""
            val m = if (r.memo.isNotBlank()) ", 메모: ${r.memo}" else ""
            "${idx + 1}. ${r.displayTime} (${r.measureTime}): ${r.systolic}/${r.diastolic} mmHg$p [${r.category.labelKo}]$m"
        }.joinToString("\n")

        val statsSummary = stats?.let {
            "총 ${it.count}건 | 평균 ${it.avgSystolic}/${it.avgDiastolic} mmHg" +
                (it.avgPulse?.let { p -> " | 평균 맥박 ${p}bpm" } ?: "") +
                " | 평균 맥압(PP) ${it.avgPulsePressure}mmHg | 평균동맥압(MAP) ${it.avgMap}mmHg" +
                " | 수축기 ${it.minSystolic}~${it.maxSystolic}, 이완기 ${it.minDiastolic}~${it.maxDiastolic}" +
                if (it.morningSurgeDetected) " | 아침 혈압 상승(Morning Surge) 경향 감지" else ""
        } ?: ""

        val defaultRisk = stats?.let { BpCategory.evaluate(it.avgSystolic, it.avgDiastolic).riskKey } ?: "normal"

        return try {
            when (mode) {
                AnalysisMode.STANDARD -> {
                    val prompt = """
                        다음 사용자의 혈압 기록을 분석하여 JSON으로 응답하세요.
                        통계: $statsSummary
                        최근 기록:
                        $recentLines

                        주의: 의료 진단이 아닌 참고용 건강 분석이며, 이상 수치가 지속되면 의료진 상담을 권장하세요.
                    """.trimIndent()
                    val raw = streamToText(
                        model = createStandardAnalysisModel(),
                        input = content { text(prompt) },
                        timeoutMs = 60_000L
                    )
                    val obj = JSONObject(extractJsonObject(raw))
                    Result.success(
                        AnalysisResult(
                            summary = obj.optString("summary", "최근 혈압 데이터 분석을 완료했습니다."),
                            riskLevel = obj.optString("riskLevel", defaultRisk),
                            advice = obj.optString("advice", raw),
                            citations = emptyList(),
                            mode = mode
                        )
                    )
                }

                AnalysisMode.THINKING -> {
                    val prompt = """
                        당신은 심층 혈압 데이터 분석 전문가입니다. 아래 기록의 아침/저녁 변동성, 수축기·이완기 맥압, 복약 전후 변화, 메모 패턴을 깊이 추론하여 구조화된 한국어 리포트를 작성하세요.
                        통계: $statsSummary
                        최근 기록:
                        $recentLines

                        형식:
                        1. 핵심 요약 (2문장)
                        2. 시간대 및 변동 패턴 분석
                        3. 생활 습관 및 측정 개선 포인트 (3가지)
                        4. 참고 안내 (의료 진단 대체 불가 및 전문의 상담 권고)
                    """.trimIndent()
                    val sb = StringBuilder()
                    withTimeout(180_000L) {
                        createHighThinkingAnalysisModel().generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let {
                                sb.append(it)
                                onStreamProgress(sb.toString())
                            }
                        }
                    }
                    val fullText = sb.toString().trim()
                    val firstLine = fullText.lineSequence().firstOrNull { it.isNotBlank() }
                        ?.removePrefix("#")?.trim()?.take(180)
                        ?: "심층 혈압 추세 분석이 완료되었습니다."
                    Result.success(
                        AnalysisResult(
                            summary = firstLine,
                            riskLevel = defaultRisk,
                            advice = fullText,
                            citations = emptyList(),
                            mode = mode
                        )
                    )
                }

                AnalysisMode.GROUNDED -> {
                    val prompt = """
                        대한고혈압학회(KSH) 및 최신 국제 혈압 관리 가이드라인을 Google 검색으로 확인하여, 아래 사용자의 혈압 기록에 도움이 되는 최신 관리 수칙과 생활 권고사항을 한국어로 정리해 주세요.
                        통계: $statsSummary
                        최근 기록:
                        $recentLines

                        반드시 참고용 정보이며 정확한 진단은 전문의와 상담해야 함을 명시하세요.
                    """.trimIndent()
                    val sb = StringBuilder()
                    val citations = linkedMapOf<String, GroundedCitation>()
                    withTimeout(75_000L) {
                        createGroundedAnalysisModel().generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let {
                                sb.append(it)
                                onStreamProgress(sb.toString())
                            }
                            chunk.candidates.firstOrNull()?.groundingMetadata?.groundingChunks?.forEach { gc ->
                                val web = gc.web
                                val uri = web?.uri
                                if (!uri.isNullOrBlank()) {
                                    citations[uri] = GroundedCitation(
                                        title = web.title?.takeIf { it.isNotBlank() } ?: uri,
                                        uri = uri
                                    )
                                }
                            }
                        }
                    }
                    val fullText = sb.toString().trim()
                    val summary = fullText.lineSequence().firstOrNull { it.isNotBlank() }
                        ?.removePrefix("#")?.trim()?.take(180)
                        ?: "최신 가이드라인 기반 혈압 분석을 완료했습니다."
                    Result.success(
                        AnalysisResult(
                            summary = summary,
                            riskLevel = defaultRisk,
                            advice = fullText,
                            citations = citations.values.toList(),
                            mode = mode
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            Result.failure(Exception("AI 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."))
        } catch (e: Exception) {
            Log.e(TAG, "Blood pressure analysis failed (mode=$mode)", e)
            Result.failure(Exception(e.localizedMessage ?: "혈압 데이터 분석 중 오류가 발생했습니다."))
        }
    }

    fun streamCoachReply(
        history: List<CoachMessage>,
        records: List<BpRecord>,
        userMessage: String
    ): Flow<String> = flow {
        val recordsContext = if (records.isEmpty()) {
            "기록 없음"
        } else {
            records.take(10).joinToString("\n") { r ->
                val pulseStr = r.pulse?.let { ", 맥박 ${it}bpm" } ?: ""
                "- ${r.displayTime} (${r.measureTime}): ${r.systolic}/${r.diastolic} mmHg$pulseStr [${r.category.labelKo}]"
            }
        }
        val chatHistory = history.takeLast(14).map { msg ->
            content(role = if (msg.role == "model") "model" else "user") {
                text(msg.text)
            }
        }
        val chat = createCoachModel(recordsContext).startChat(history = chatHistory)
        val sb = StringBuilder()
        withTimeout(60_000L) {
            chat.sendMessageStream(userMessage).collect { chunk ->
                chunk.text?.let {
                    sb.append(it)
                    emit(sb.toString())
                }
            }
        }
    }

    suspend fun generateWellnessImage(
        promptText: String,
        aspectRatio: StudioAspectRatio,
        referenceBitmap: Bitmap?
    ): Result<Bitmap> {
        return try {
            ensureFirebaseAiReady()
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(aspectRatio.ratio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
            val model = Firebase.ai.generativeModel(
                modelName = IMAGE_MODEL,
                generationConfig = config
            )
            val bitmap = withTimeout(60_000L) {
                val response = if (referenceBitmap != null) {
                    model.generateContent(
                        content {
                            image(referenceBitmap)
                            text(promptText)
                        }
                    )
                } else {
                    model.generateContent(promptText)
                }
                response.candidates.firstOrNull()
                    ?.content?.parts
                    ?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()
                    ?.image
            }
            if (bitmap != null) {
                Result.success(bitmap)
            } else {
                Result.failure(Exception("모델이 이미지를 반환하지 않았습니다. 다른 프롬프트로 시도해 주세요."))
            }
        } catch (e: TimeoutCancellationException) {
            Result.failure(Exception("이미지 생성 시간이 60초를 초과했습니다. 잠시 후 다시 시도해 주세요."))
        } catch (e: QuotaExceededException) {
            Result.failure(Exception("이미지 생성 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            Result.failure(Exception(e.localizedMessage ?: "이미지 생성에 실패했습니다."))
        }
    }

    private suspend fun streamToText(
        model: GenerativeModel,
        input: com.google.firebase.ai.type.Content,
        timeoutMs: Long
    ): String = withTimeout(timeoutMs) {
        val sb = StringBuilder()
        model.generateContentStream(input).collect { chunk ->
            chunk.text?.let { sb.append(it) }
        }
        sb.toString().trim()
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }
}
