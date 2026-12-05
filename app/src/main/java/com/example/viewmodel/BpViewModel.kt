package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiRepository
import com.example.data.AnalysisMode
import com.example.data.AnalysisPeriod
import com.example.data.AnalysisResult
import com.example.data.BpAiAnalysis
import com.example.data.BpRecord
import com.example.data.BpRepository
import com.example.data.ClipboardFilterMode
import com.example.data.CoachMessage
import com.example.data.ExtractedBpReading
import com.example.data.MeasureTimeOptions
import com.example.data.MeasurementArm
import com.example.data.MeasurementPosture
import com.example.data.PPG_ESTIMATE_TAG
import com.example.data.StudioAspectRatio
import com.example.data.UiState
import com.example.data.exportRecordsToJson
import com.example.data.filterRecordsByPeriod
import com.example.data.parseRecordsFromBackupJson
import com.example.ppg.PpgCalibration
import com.example.ppg.PpgMeasurementResult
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
    data class Error(
        val message: String,
        val preview: Bitmap? = null,
        val source: String = "camera"
    ) : ScanUiState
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
    val arm: MeasurementArm = MeasurementArm.LEFT,
    val posture: MeasurementPosture = MeasurementPosture.SITTING,
    val measureTime: String = MeasureTimeOptions.first(),
    val memo: String = "",
    val source: String = "manual",
    val isSaving: Boolean = false
)

class BpViewModel(
    private val bpRepository: BpRepository,
    private val aiRepository: AiRepository,
    private val currentUserId: String,
    val isGuestMode: Boolean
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

    private val _clipboardFilter = MutableStateFlow(ClipboardFilterMode.HOSPITAL_REPORT)
    val clipboardFilter: StateFlow<ClipboardFilterMode> = _clipboardFilter.asStateFlow()

    private val _selectedPeriod = MutableStateFlow(AnalysisPeriod.DAYS_14)
    val selectedPeriod: StateFlow<AnalysisPeriod> = _selectedPeriod.asStateFlow()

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

    private val _ppgCalibration = MutableStateFlow(bpRepository.getPpgCalibration())
    val ppgCalibration: StateFlow<PpgCalibration> = _ppgCalibration.asStateFlow()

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

    fun swapFormSystolicDiastolic() {
        _formState.update { it.copy(systolic = it.diastolic, diastolic = it.systolic) }
        showMessage("수축기와 이완기 수치를 맞바꾸었습니다.")
    }

    fun updateArm(arm: MeasurementArm) {
        _formState.update { it.copy(arm = arm) }
    }

    fun updatePosture(posture: MeasurementPosture) {
        _formState.update { it.copy(posture = posture) }
    }

    fun updateMeasureTime(value: String) {
        _formState.update { it.copy(measureTime = value) }
    }

    fun updateMemo(value: String) {
        _formState.update { it.copy(memo = value.take(200)) }
    }

    fun clearForm() {
        _formState.update {
            BpFormState(
                arm = it.arm,
                posture = it.posture,
                measureTime = it.measureTime
            )
        }
    }

    fun setClipboardFilter(mode: ClipboardFilterMode) {
        _clipboardFilter.value = mode
    }

    fun selectAnalysisPeriod(period: AnalysisPeriod) {
        _selectedPeriod.value = period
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
        if (sys !in 50..280 || dia !in 30..180) {
            showMessage("혈압 수치는 수축기 50~280, 이완기 30~180 범위로 입력해 주세요.")
            return
        }
        if (sys <= dia) {
            showMessage("수축기 혈압은 이완기 혈압보다 높아야 합니다. '바꾸기' 버튼으로 교정해 주세요.")
            return
        }
        if (current.pulse.isNotBlank() && (pulse == null || pulse !in 30..240)) {
            showMessage("맥박은 30~240 bpm 범위로 입력해 주세요.")
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSaving = true) }
            val result = bpRepository.addRecord(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                arm = current.arm.code,
                posture = current.posture.code,
                measureTime = current.measureTime,
                memo = current.memo,
                source = current.source
            )
            _formState.update { it.copy(isSaving = false) }
            result.onSuccess {
                clearForm()
                showMessage(
                    if (isGuestMode) "혈압 기록이 기기에 안전하게 저장되었습니다!"
                    else "혈압 기록이 클라우드에 동기화되었습니다!"
                )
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

    // --- JSON Backup Export & Import ---

    fun buildBackupJson(): String? {
        val records = (recordsState.value as? UiState.Success)?.data.orEmpty()
        if (records.isEmpty()) return null
        return exportRecordsToJson(records)
    }

    fun importBackupJson(jsonText: String) {
        viewModelScope.launch {
            parseRecordsFromBackupJson(jsonText)
                .onSuccess { parsed ->
                    if (parsed.isEmpty()) {
                        showMessage("가져올 유효한 혈압 기록이 파일에 없습니다.")
                        return@onSuccess
                    }
                    bpRepository.importRecords(parsed)
                        .onSuccess { count -> showMessage("JSON 백업에서 ${count}건의 혈압 기록을 복원했습니다.") }
                        .onFailure { err -> showMessage(err.localizedMessage ?: "백업 복원에 실패했습니다.") }
                }
                .onFailure {
                    showMessage("올바른 JSON 백업 파일 형식이 아닙니다.")
                }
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
                        message = err.localizedMessage ?: "사진에서 혈압 수치를 읽지 못했습니다. 사진을 보며 아래에서 직접 입력할 수 있습니다.",
                        preview = bitmap,
                        source = source
                    )
                }
        }
    }

    fun applyValuesToForm(systolic: String, diastolic: String, pulse: String, source: String) {
        _formState.update {
            it.copy(
                systolic = systolic.filter { c -> c.isDigit() }.take(3),
                diastolic = diastolic.filter { c -> c.isDigit() }.take(3),
                pulse = pulse.filter { c -> c.isDigit() }.take(3),
                memo = if (it.memo.isBlank()) "카메라 스캔 확인 완료" else it.memo,
                source = source
            )
        }
        showMessage("확인된 혈압 수치를 입력칸에 채웠습니다.")
    }

    fun saveReviewedScanValues(
        systolicStr: String,
        diastolicStr: String,
        pulseStr: String,
        source: String,
        onSaved: () -> Unit
    ) {
        val sys = systolicStr.toIntOrNull()
        val dia = diastolicStr.toIntOrNull()
        val pulse = pulseStr.toIntOrNull()

        if (sys == null || dia == null) {
            showMessage("수축기와 이완기 수치를 모두 입력해 주세요.")
            return
        }
        if (sys !in 50..280 || dia !in 30..180) {
            showMessage("수축기 50~280, 이완기 30~180 범위로 입력해 주세요.")
            return
        }
        if (sys <= dia) {
            showMessage("수축기가 이완기보다 높아야 합니다. '교정' 버튼으로 값을 바꿔주세요.")
            return
        }
        if (pulseStr.isNotBlank() && (pulse == null || pulse !in 30..240)) {
            showMessage("맥박은 30~240 bpm 범위로 입력해 주세요.")
            return
        }

        viewModelScope.launch {
            val form = _formState.value
            val result = bpRepository.addRecord(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                arm = form.arm.code,
                posture = form.posture.code,
                measureTime = form.measureTime,
                memo = if (source == "camera") "카메라 스캔 기록" else "사진 판독 기록",
                source = source
            )
            result.onSuccess {
                _scanState.value = ScanUiState.Idle
                showMessage("혈압(${sys}/${dia} mmHg)이 저장되었습니다!")
                onSaved()
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "스캔 기록 저장에 실패했습니다.")
            }
        }
    }

    fun resetScanState() {
        _scanState.value = ScanUiState.Idle
    }

    // --- Finger PPG Calibration & Saving ---

    fun updatePpgCalibration(sysStr: String, diaStr: String, pulseStr: String): Boolean {
        val sys = sysStr.toIntOrNull()
        val dia = diaStr.toIntOrNull()
        val pulse = pulseStr.toIntOrNull() ?: 72
        if (sys == null || dia == null || sys !in 70..220 || dia !in 40..140 || sys <= dia) {
            showMessage("보정 혈압은 수축기 70~220, 이완기 40~140(수축기 > 이완기) 범위로 입력해 주세요.")
            return false
        }
        val safePulse = pulse.coerceIn(40, 150)
        val cal = PpgCalibration(refSystolic = sys, refDiastolic = dia, refPulse = safePulse)
        bpRepository.savePpgCalibration(cal)
        _ppgCalibration.value = cal
        showMessage("PPG 기준 보정 혈압이 ${sys}/${dia} mmHg (맥박 ${safePulse}bpm)로 저장되었습니다.")
        return true
    }

    fun applyPpgResultToForm(result: PpgMeasurementResult) {
        _formState.update {
            it.copy(
                systolic = result.estimatedSystolic.toString(),
                diastolic = result.estimatedDiastolic.toString(),
                pulse = result.bpm.toString(),
                memo = "$PPG_ESTIMATE_TAG 보정 ${result.calibration.refSystolic}/${result.calibration.refDiastolic} · RMSSD ${result.rmssdMs}ms",
                source = "camera"
            )
        }
        showMessage("PPG 추정치(${result.estimatedSystolic}/${result.estimatedDiastolic} mmHg, ${result.bpm}bpm)를 입력칸에 채웠습니다.")
    }

    fun savePpgEstimate(result: PpgMeasurementResult, onSaved: () -> Unit) {
        viewModelScope.launch {
            val form = _formState.value
            val memo = "$PPG_ESTIMATE_TAG 보정 ${result.calibration.refSystolic}/${result.calibration.refDiastolic} · RMSSD ${result.rmssdMs}ms"
            val res = bpRepository.addRecord(
                systolic = result.estimatedSystolic,
                diastolic = result.estimatedDiastolic,
                pulse = result.bpm,
                arm = form.arm.code,
                posture = form.posture.code,
                measureTime = form.measureTime,
                memo = memo,
                source = "camera"
            )
            res.onSuccess {
                showMessage("$PPG_ESTIMATE_TAG ${result.estimatedSystolic}/${result.estimatedDiastolic} mmHg (맥박 ${result.bpm}bpm)가 저장되었습니다.")
                onSaved()
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "PPG 측정 결과 저장에 실패했습니다.")
            }
        }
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
        val allRecords = (recordsState.value as? UiState.Success)?.data.orEmpty()
        val targetRecords = filterRecordsByPeriod(allRecords, _selectedPeriod.value)
        if (targetRecords.isEmpty()) {
            showMessage("선택한 기간(${_selectedPeriod.value.labelKo})에 분석할 혈압 기록이 없습니다.")
            return
        }
        val mode = _selectedAnalysisMode.value
        viewModelScope.launch {
            _analysisRunState.value = AnalysisRunState.Loading(mode)
            val result = aiRepository.analyzeBloodPressure(targetRecords, mode) { partial ->
                _analysisRunState.value = AnalysisRunState.Loading(mode, partial)
            }
            result.onSuccess { analysis ->
                _analysisRunState.value = AnalysisRunState.Success(analysis)
                bpRepository.saveAnalysis(
                    summary = analysis.summary,
                    riskLevel = analysis.riskLevel,
                    advice = analysis.advice,
                    recordCount = targetRecords.size,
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
