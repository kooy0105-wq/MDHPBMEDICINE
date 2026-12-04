package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiRepository
import com.example.data.AnalysisMode
import com.example.data.AnalysisResult
import com.example.data.BpAiAnalysis
import com.example.data.BpRecord
import com.example.data.BpRepository
import com.example.data.ClipboardFilterMode
import com.example.data.CoachMessage
import com.example.data.ExtractedBpReading
import com.example.data.MeasureTimeOptions
import com.example.data.StudioAspectRatio
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data class Scanning(val preview: Bitmap?) : ScanUiState
    data class Success(
        val reading: ExtractedBpReading,
        val preview: Bitmap?,
        val source: String
    ) : ScanUiState
    data class Error(val message: String, val preview: Bitmap? = null) : ScanUiState
}

sealed interface AnalysisRunState {
    data object Idle : AnalysisRunState
    data class Loading(val mode: AnalysisMode, val partialText: String = "") : AnalysisRunState
    data class Success(val result: AnalysisResult) : AnalysisRunState
    data class Error(val message: String) : AnalysisRunState
}

sealed interface ImageStudioUiState {
    data object Idle : ImageStudioUiState
    data object Loading : ImageStudioUiState
    data class Success(val bitmap: Bitmap) : ImageStudioUiState
    data class Error(val message: String) : ImageStudioUiState
}

data class BpFormState(
    val systolic: String = "",
    val diastolic: String = "",
    val pulse: String = "",
    val measureTime: String = MeasureTimeOptions.first(),
    val memo: String = "",
    val source: String = "manual",
    val isSaving: Boolean = false
)

class BpViewModel(
    private val bpRepository: BpRepository,
    private val aiRepository: AiRepository,
    private val currentUserId: String
) : ViewModel() {

    val recordsState: StateFlow<UiState<List<BpRecord>>> = bpRepository.observeRecords(currentUserId)
        .map<List<BpRecord>, UiState<List<BpRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing bp_records", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "혈압 기록을 불러오지 못했습니다."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val analysesState: StateFlow<UiState<List<BpAiAnalysis>>> = bpRepository.observeAnalyses(currentUserId)
        .map<List<BpAiAnalysis>, UiState<List<BpAiAnalysis>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing ai_analyses", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "AI 분석 기록을 불러오지 못했습니다."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val chatState: StateFlow<UiState<List<CoachMessage>>> = bpRepository.observeChatMessages(currentUserId)
        .map<List<CoachMessage>, UiState<List<CoachMessage>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing chat_messages", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "코치 대화 내역을 불러오지 못했습니다."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _formState = MutableStateFlow(BpFormState())
    val formState: StateFlow<BpFormState> = _formState.asStateFlow()

    private val _clipboardFilter = MutableStateFlow(ClipboardFilterMode.ALL)
    val clipboardFilter: StateFlow<ClipboardFilterMode> = _clipboardFilter.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _scanState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val scanState: StateFlow<ScanUiState> = _scanState.asStateFlow()

    private val _analysisRunState = MutableStateFlow<AnalysisRunState>(AnalysisRunState.Idle)
    val analysisRunState: StateFlow<AnalysisRunState> = _analysisRunState.asStateFlow()

    private val _selectedAnalysisMode = MutableStateFlow(AnalysisMode.STANDARD)
    val selectedAnalysisMode: StateFlow<AnalysisMode> = _selectedAnalysisMode.asStateFlow()

    private val _quickTip = MutableStateFlow<String?>(null)
    val quickTip: StateFlow<String?> = _quickTip.asStateFlow()

    private val _isQuickTipLoading = MutableStateFlow(false)
    val isQuickTipLoading: StateFlow<Boolean> = _isQuickTipLoading.asStateFlow()

    private val _streamingCoachReply = MutableStateFlow<String?>(null)
    val streamingCoachReply: StateFlow<String?> = _streamingCoachReply.asStateFlow()

    private val _isCoachResponding = MutableStateFlow(false)
    val isCoachResponding: StateFlow<Boolean> = _isCoachResponding.asStateFlow()

    private val _imageStudioState = MutableStateFlow<ImageStudioUiState>(ImageStudioUiState.Idle)
    val imageStudioState: StateFlow<ImageStudioUiState> = _imageStudioState.asStateFlow()

    private val _studioAspectRatio = MutableStateFlow(StudioAspectRatio.R_1_1)
    val studioAspectRatio: StateFlow<StudioAspectRatio> = _studioAspectRatio.asStateFlow()

    private val _studioReferenceBitmap = MutableStateFlow<Bitmap?>(null)
    val studioReferenceBitmap: StateFlow<Bitmap?> = _studioReferenceBitmap.asStateFlow()

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun updateSystolic(value: String) {
        _formState.update { it.copy(systolic = value.filter { c -> c.isDigit() }.take(3)) }
    }

    fun updateDiastolic(value: String) {
        _formState.update { it.copy(diastolic = value.filter { c -> c.isDigit() }.take(3)) }
    }

    fun updatePulse(value: String) {
        _formState.update { it.copy(pulse = value.filter { c -> c.isDigit() }.take(3)) }
    }

    fun updateMeasureTime(value: String) {
        _formState.update { it.copy(measureTime = value) }
    }

    fun updateMemo(value: String) {
        _formState.update { it.copy(memo = value.take(200)) }
    }

    fun clearForm() {
        _formState.update {
            BpFormState(measureTime = it.measureTime)
        }
    }

    fun setClipboardFilter(mode: ClipboardFilterMode) {
        _clipboardFilter.value = mode
    }

    fun saveFormRecord() {
        val current = _formState.value
        val sys = current.systolic.toIntOrNull()
        val dia = current.diastolic.toIntOrNull()
        val pulse = current.pulse.toIntOrNull()

        if (sys == null || dia == null) {
            showMessage("수축기(최고)와 이완기(최저) 혈압을 모두 입력해 주세요.")
            return
        }
        if (sys !in 40..300 || dia !in 20..200) {
            showMessage("혈압 수치는 수축기 40~300, 이완기 20~200 범위로 입력해 주세요.")
            return
        }
        if (current.pulse.isNotBlank() && (pulse == null || pulse !in 30..250)) {
            showMessage("맥박은 30~250 bpm 범위로 입력해 주세요.")
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSaving = true) }
            val result = bpRepository.addRecord(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                measureTime = current.measureTime,
                memo = current.memo,
                source = current.source
            )
            _formState.update { it.copy(isSaving = false) }
            result.onSuccess {
                clearForm()
                showMessage("혈압 기록이 클라우드에 저장되었습니다!")
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "혈압 기록 저장에 실패했습니다.")
            }
        }
    }

    fun deleteRecord(recordId: String) {
        viewModelScope.launch {
            bpRepository.deleteRecord(recordId)
                .onSuccess { showMessage("혈압 기록을 삭제했습니다.") }
                .onFailure { showMessage(it.localizedMessage ?: "삭제에 실패했습니다.") }
        }
    }

    fun deleteAllRecords() {
        val ids = (recordsState.value as? UiState.Success)?.data?.map { it.id }.orEmpty()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bpRepository.deleteAllRecords(ids)
                .onSuccess { showMessage("모든 혈압 기록이 삭제되었습니다.") }
                .onFailure { showMessage(it.localizedMessage ?: "전체 삭제에 실패했습니다.") }
        }
    }

    // --- Camera / Photo Vision OCR ---

    fun scanBpPhoto(bitmap: Bitmap, source: String) {
        viewModelScope.launch {
            _scanState.value = ScanUiState.Scanning(bitmap)
            aiRepository.extractBpFromPhoto(bitmap)
                .onSuccess { reading ->
                    _scanState.value = ScanUiState.Success(reading, bitmap, source)
                }
                .onFailure { err ->
                    _scanState.value = ScanUiState.Error(
                        message = err.localizedMessage ?: "사진에서 혈압 수치를 읽지 못했습니다.",
                        preview = bitmap
                    )
                }
        }
    }

    fun applyScanToForm(reading: ExtractedBpReading, source: String) {
        _formState.update {
            it.copy(
                systolic = reading.systolic?.toString() ?: it.systolic,
                diastolic = reading.diastolic?.toString() ?: it.diastolic,
                pulse = reading.pulse?.toString() ?: it.pulse,
                memo = if (it.memo.isBlank()) "카메라 자동 판독" else it.memo,
                source = source
            )
        }
        showMessage("판독된 혈압 수치를 입력칸에 채웠습니다.")
    }

    fun saveScannedReadingDirectly(reading: ExtractedBpReading, source: String, onSaved: () -> Unit) {
        val sys = reading.systolic
        val dia = reading.diastolic
        if (sys == null || dia == null) {
            showMessage("수축기/이완기 수치가 모두 판독되지 않아 입력칸에서 확인해 주세요.")
            return
        }
        viewModelScope.launch {
            val result = bpRepository.addRecord(
                systolic = sys,
                diastolic = dia,
                pulse = reading.pulse,
                measureTime = _formState.value.measureTime,
                memo = if (source == "camera") "카메라 스캔 자동 기록" else "사진 분석 자동 기록",
                source = source
            )
            result.onSuccess {
                _scanState.value = ScanUiState.Idle
                showMessage("스캔된 혈압(${sys}/${dia} mmHg)이 저장되었습니다!")
                onSaved()
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "스캔 기록 저장에 실패했습니다.")
            }
        }
    }

    fun resetScanState() {
        _scanState.value = ScanUiState.Idle
    }

    // --- Blood Pressure Data Analysis & Low-Latency Quick Tip ---

    fun selectAnalysisMode(mode: AnalysisMode) {
        _selectedAnalysisMode.value = mode
    }

    fun fetchQuickTip() {
        val latest = (recordsState.value as? UiState.Success)?.data?.firstOrNull()
        viewModelScope.launch {
            _isQuickTipLoading.value = true
            aiRepository.generateQuickTip(latest)
                .onSuccess { tip -> _quickTip.value = tip }
                .onFailure { err -> showMessage(err.localizedMessage ?: "빠른 팁을 가져오지 못했습니다.") }
            _isQuickTipLoading.value = false
        }
    }

    fun runBloodPressureAnalysis() {
        val records = (recordsState.value as? UiState.Success)?.data.orEmpty()
        if (records.isEmpty()) {
            showMessage("분석할 혈압 기록을 먼저 1건 이상 저장해 주세요.")
            return
        }
        val mode = _selectedAnalysisMode.value
        viewModelScope.launch {
            _analysisRunState.value = AnalysisRunState.Loading(mode)
            val result = aiRepository.analyzeBloodPressure(records, mode) { partial ->
                _analysisRunState.value = AnalysisRunState.Loading(mode, partial)
            }
            result.onSuccess { analysis ->
                _analysisRunState.value = AnalysisRunState.Success(analysis)
                bpRepository.saveAnalysis(
                    summary = analysis.summary,
                    riskLevel = analysis.riskLevel,
                    advice = analysis.advice,
                    recordCount = records.size,
                    mode = mode.id
                )
            }.onFailure { err ->
                _analysisRunState.value = AnalysisRunState.Error(
                    err.localizedMessage ?: "혈압 데이터 분석에 실패했습니다."
                )
            }
        }
    }

    fun deleteSavedAnalysis(analysisId: String) {
        viewModelScope.launch {
            bpRepository.deleteAnalysis(analysisId)
                .onFailure { showMessage(it.localizedMessage ?: "분석 기록 삭제에 실패했습니다.") }
        }
    }

    // --- AI Health Coach Chatbot ---

    fun sendCoachMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isCoachResponding.value) return
        val history = (chatState.value as? UiState.Success)?.data.orEmpty()
        val records = (recordsState.value as? UiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _isCoachResponding.value = true
            _streamingCoachReply.value = ""
            bpRepository.addChatMessage("user", text)

            var finalReply = ""
            try {
                aiRepository.streamCoachReply(history, records, text).collect { partial ->
                    finalReply = partial
                    _streamingCoachReply.value = partial
                }
                if (finalReply.isNotBlank()) {
                    bpRepository.addChatMessage("model", finalReply)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Coach stream failed", e)
                showMessage(e.localizedMessage ?: "AI 코치 응답 중 오류가 발생했습니다.")
            } finally {
                _streamingCoachReply.value = null
                _isCoachResponding.value = false
            }
        }
    }

    fun clearCoachHistory() {
        val ids = (chatState.value as? UiState.Success)?.data?.map { it.id }.orEmpty()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bpRepository.clearChatMessages(ids)
                .onSuccess { showMessage("대화 기록을 비웠습니다.") }
                .onFailure { showMessage(it.localizedMessage ?: "대화 초기화에 실패했습니다.") }
        }
    }

    // --- Runtime Image Studio ---

    fun selectStudioAspectRatio(ratio: StudioAspectRatio) {
        _studioAspectRatio.value = ratio
    }

    fun setStudioReferenceBitmap(bitmap: Bitmap?) {
        _studioReferenceBitmap.value = bitmap
    }

    fun generateWellnessCard(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) {
            showMessage("이미지 생성 프롬프트를 입력해 주세요.")
            return
        }
        viewModelScope.launch {
            _imageStudioState.value = ImageStudioUiState.Loading
            aiRepository.generateWellnessImage(
                promptText = trimmed,
                aspectRatio = _studioAspectRatio.value,
                referenceBitmap = _studioReferenceBitmap.value
            ).onSuccess { bitmap ->
                _imageStudioState.value = ImageStudioUiState.Success(bitmap)
            }.onFailure { err ->
                _imageStudioState.value = ImageStudioUiState.Error(
                    err.localizedMessage ?: "이미지 생성에 실패했습니다."
                )
            }
        }
    }

    private companion object {
        const val TAG = "BpViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
