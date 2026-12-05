package com.example.ppg

import android.graphics.ImageFormat
import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PpgCalibration(
    val refSystolic: Int = 120,
    val refDiastolic: Int = 80,
    val refPulse: Int = 72
)

data class PpgFrameMetrics(
    val meanY: Double,
    val meanV: Double,
    val signalValue: Double,
    val isFingerDetected: Boolean
)

data class PpgLiveSnapshot(
    val progress: Float,
    val elapsedSeconds: Int,
    val totalSeconds: Int,
    val fingerDetected: Boolean,
    val currentBpm: Int?,
    val waveform: List<Float>,
    val redRatio: Float
)

data class PpgMeasurementResult(
    val bpm: Int,
    val rmssdMs: Int,
    val estimatedSystolic: Int,
    val estimatedDiastolic: Int,
    val avgRiseTimeMs: Int,
    val signalQualityLabel: String,
    val calibration: PpgCalibration
)

/**
 * CameraX ImageAnalysis (YUV_420_888)에서 Bitmap 변환 없이 직접 Y/V(Cr) 평면을 샘플링하고,
 * 0.7Hz~3.5Hz 밴드패스 + 이동평균 필터링으로 심박수(BPM), RMSSD, 보정 기반 PPG 혈압 추정치를 계산합니다.
 */
object PpgFrameAnalyzer {

    /**
     * YUV_420_888 프레임 중앙부(50% ROI)에서 Y(휘도)와 V(Cr, 적색 성분) 평균을
     * 별도 Bitmap 할당 없이 직접 추출합니다 (OOM 방지).
     */
    fun extractMetrics(image: ImageProxy): PpgFrameMetrics {
        if (image.format != ImageFormat.YUV_420_888 || image.planes.size < 3) {
            return PpgFrameMetrics(0.0, 128.0, 0.0, false)
        }

        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) {
            return PpgFrameMetrics(0.0, 128.0, 0.0, false)
        }

        val yPlane = image.planes[0]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val vBuffer = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val startX = width / 4
        val endX = (width * 3) / 4
        val startY = height / 4
        val endY = (height * 3) / 4
        val step = 4

        var ySum = 0L
        var yCount = 0
        val yCap = yBuffer.capacity()
        var row = startY
        while (row < endY) {
            val rowOffset = row * yRowStride
            var col = startX
            while (col < endX) {
                val idx = rowOffset + col * yPixelStride
                if (idx in 0 until yCap) {
                    ySum += (yBuffer.get(idx).toInt() and 0xFF)
                    yCount++
                }
                col += step
            }
            row += step
        }

        val chromaWidth = width / 2
        val chromaHeight = height / 2
        val cStartX = chromaWidth / 4
        val cEndX = (chromaWidth * 3) / 4
        val cStartY = chromaHeight / 4
        val cEndY = (chromaHeight * 3) / 4
        val cStep = 2

        var vSum = 0L
        var vCount = 0
        val vCap = vBuffer.capacity()
        var cRow = cStartY
        while (cRow < cEndY) {
            val rowOffset = cRow * vRowStride
            var cCol = cStartX
            while (cCol < cEndX) {
                val idx = rowOffset + cCol * vPixelStride
                if (idx in 0 until vCap) {
                    vSum += (vBuffer.get(idx).toInt() and 0xFF)
                    vCount++
                }
                cCol += cStep
            }
            cRow += cStep
        }

        val meanY = if (yCount > 0) ySum.toDouble() / yCount else 0.0
        val meanV = if (vCount > 0) vSum.toDouble() / vCount else 128.0

        // 손가락이 후면 카메라 + 플래시를 밀착 덮었을 때 적색 크로마(V/Cr)가 145 이상으로 상승하고
        // 완전 암흑(<25)이나 과노출 백색(Y>250 & V<140)이 아닌 상태를 감지합니다.
        val isFingerDetected = meanV >= 145.0 && meanY in 25.0..248.0

        // 적색 성분(V)과 휘도(Y)를 결합해 혈류량 변화에 민감한 PPG 원신호 구성
        val signalValue = meanV * 0.72 + meanY * 0.28

        return PpgFrameMetrics(
            meanY = meanY,
            meanV = meanV,
            signalValue = signalValue,
            isFingerDetected = isFingerDetected
        )
    }
}

class PpgSessionEngine(
    private val durationMs: Long = 15_000L
) {
    private data class RawSample(val timeMs: Long, val value: Double)

    private val samples = ArrayList<RawSample>(600)
    private var accumulatedValidMs = 0L
    private var lastValidTimestampMs: Long? = null
    private var consecutiveInvalidFrames = 0
    private var lastLiveBpm: Int? = null

    fun reset() {
        samples.clear()
        accumulatedValidMs = 0L
        lastValidTimestampMs = null
        consecutiveInvalidFrames = 0
        lastLiveBpm = null
    }

    /**
     * 새 프레임을 입력받아 실시간 스냅샷을 반환합니다.
     * 15초 유효 신호가 수집되면 [Pair.second]에 최종 계산 결과를 담아 반환합니다.
     */
    fun onFrame(
        timestampMs: Long,
        metrics: PpgFrameMetrics,
        calibration: PpgCalibration
    ): Pair<PpgLiveSnapshot, PpgMeasurementResult?> {
        val fingerOk: Boolean
        if (metrics.isFingerDetected) {
            consecutiveInvalidFrames = 0
            fingerOk = true
            val prevTs = lastValidTimestampMs
            if (prevTs != null) {
                val dt = (timestampMs - prevTs).coerceIn(0L, 120L)
                accumulatedValidMs += dt
            }
            lastValidTimestampMs = timestampMs
            samples.add(RawSample(accumulatedValidMs, metrics.signalValue))
        } else {
            consecutiveInvalidFrames++
            fingerOk = consecutiveInvalidFrames < 4
            if (!fingerOk) {
                // 손가락이 떨어지면 시간 누적을 일시 정지
                lastValidTimestampMs = null
            }
        }

        val progress = (accumulatedValidMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val elapsedSec = (accumulatedValidMs / 1000L).toInt().coerceIn(0, (durationMs / 1000L).toInt())
        val redStrength = ((metrics.meanV - 128.0) / 80.0).toFloat().coerceIn(0f, 1f)

        val liveWaveform = buildLiveWaveform(windowSamples = 110)

        // 3.5초 이상 쌓이면 0.5초 간격으로 실시간 BPM 추정 갱신
        if (fingerOk && samples.size >= 90 && samples.size % 15 == 0) {
            val recentSlice = samples.takeLast(minOf(samples.size, 240))
            val quick = analyzeSamples(recentSlice, calibration)
            if (quick != null) {
                lastLiveBpm = quick.bpm
            }
        }

        val snapshot = PpgLiveSnapshot(
            progress = progress,
            elapsedSeconds = elapsedSec,
            totalSeconds = (durationMs / 1000L).toInt(),
            fingerDetected = fingerOk,
            currentBpm = lastLiveBpm,
            waveform = liveWaveform,
            redRatio = redStrength
        )

        val finalResult = if (accumulatedValidMs >= durationMs && samples.size >= 150) {
            analyzeSamples(samples, calibration) ?: buildFallbackResult(calibration)
        } else {
            null
        }

        return snapshot to finalResult
    }

    private fun buildLiveWaveform(windowSamples: Int): List<Float> {
        if (samples.size < 6) return emptyList()
        val tail = samples.takeLast(windowSamples + 24).map { it.value }
        val filtered = bandpassFilter(tail, sampleRateHz = 30.0)
        val display = filtered.takeLast(windowSamples)
        if (display.isEmpty()) return emptyList()
        val maxAbs = display.maxOf { abs(it) }.coerceAtLeast(0.05)
        return display.map { (it / maxAbs).toFloat().coerceIn(-1f, 1f) }
    }

    private fun analyzeSamples(
        raw: List<RawSample>,
        calibration: PpgCalibration
    ): PpgMeasurementResult? {
        if (raw.size < 60) return null
        val startMs = raw.first().timeMs
        val endMs = raw.last().timeMs
        val spanMs = endMs - startMs
        if (spanMs < 2500L) return null

        // 1) 30Hz 균일 그리드로 선형 보간 리샘플링
        val fs = 30.0
        val stepMs = 1000.0 / fs
        val count = ((spanMs / stepMs).toInt() + 1).coerceAtMost(900)
        val uniform = DoubleArray(count)
        var rawIdx = 0
        for (i in 0 until count) {
            val t = startMs + i * stepMs
            while (rawIdx < raw.size - 2 && raw[rawIdx + 1].timeMs < t) {
                rawIdx++
            }
            val s0 = raw[rawIdx]
            val s1 = raw[(rawIdx + 1).coerceAtMost(raw.lastIndex)]
            val denom = (s1.timeMs - s0.timeMs).toDouble()
            uniform[i] = if (denom > 0.0) {
                val frac = ((t - s0.timeMs) / denom).coerceIn(0.0, 1.0)
                s0.value + (s1.value - s0.value) * frac
            } else {
                s0.value
            }
        }

        // 2) 초기 안정화 구간(앞 0.8초) 제외 후 0.7Hz~3.5Hz 이동평균 밴드패스 적용
        val trimStart = if (uniform.size > 180) 24 else 0
        val trimmed = uniform.copyOfRange(trimStart, uniform.size).toList()
        val filtered = bandpassFilter(trimmed, sampleRateHz = fs)
        if (filtered.size < 45) return null

        // 3) 적응형 피크 검출 (불응기 300ms ≈ 최대 200bpm)
        val mean = filtered.average()
        val std = sqrt(filtered.map { (it - mean).pow(2) }.average()).coerceAtLeast(1e-4)
        val threshold = mean + std * 0.35
        val minDistanceFrames = (0.30 * fs).roundToInt().coerceAtLeast(6)

        val peakIndices = mutableListOf<Int>()
        for (i in 1 until filtered.lastIndex) {
            val v = filtered[i]
            if (v > threshold && v >= filtered[i - 1] && v > filtered[i + 1]) {
                if (peakIndices.isEmpty() || i - peakIndices.last() >= minDistanceFrames) {
                    peakIndices.add(i)
                } else if (v > filtered[peakIndices.last()]) {
                    peakIndices[peakIndices.lastIndex] = i
                }
            }
        }

        if (peakIndices.size < 3) return null

        // 4) RR 간격 계산 및 생리학적 범위(330ms~1450ms) + 중앙값 이상치 제거
        val rawRrMs = mutableListOf<Double>()
        for (i in 1 until peakIndices.size) {
            val rr = (peakIndices[i] - peakIndices[i - 1]) * stepMs
            if (rr in 330.0..1450.0) {
                rawRrMs.add(rr)
            }
        }
        if (rawRrMs.size < 2) return null

        val sortedRr = rawRrMs.sorted()
        val medianRr = sortedRr[sortedRr.size / 2]
        val cleanRr = rawRrMs.filter { abs(it - medianRr) <= medianRr * 0.28 }
        val finalRr = if (cleanRr.size >= 2) cleanRr else rawRrMs

        val avgRrMs = finalRr.average()
        val bpm = (60_000.0 / avgRrMs).roundToInt().coerceIn(42, 185)

        // 5) 심박 변이도 RMSSD 계산
        var diffSqSum = 0.0
        var diffCount = 0
        for (i in 1 until finalRr.size) {
            val d = finalRr[i] - finalRr[i - 1]
            diffSqSum += d * d
            diffCount++
        }
        val rmssd = if (diffCount > 0) sqrt(diffSqSum / diffCount).roundToInt().coerceIn(5, 180) else 32

        // 6) 맥파 상승시간(Valley -> Peak) 계산
        val riseTimesMs = mutableListOf<Double>()
        for (pIdx in peakIndices) {
            val searchStart = (pIdx - (0.35 * fs).roundToInt()).coerceAtLeast(0)
            var minIdx = pIdx
            var minVal = filtered[pIdx]
            for (j in searchStart until pIdx) {
                if (filtered[j] < minVal) {
                    minVal = filtered[j]
                    minIdx = j
                }
            }
            val rtMs = (pIdx - minIdx) * stepMs
            if (rtMs in 60.0..320.0) {
                riseTimesMs.add(rtMs)
            }
        }
        val avgRiseTimeMs = if (riseTimesMs.isNotEmpty()) riseTimesMs.average().roundToInt() else 145

        // 7) 보정 기준 혈압 + 맥파 특성(BPM 변화, 상승시간 변화) 기반 PPG 혈압 추정치(참고용)
        val hrDelta = bpm - calibration.refPulse
        val riseDelta = (145.0 - avgRiseTimeMs) * 0.12
        val sysAdjust = (hrDelta * 0.35 + riseDelta).coerceIn(-18.0, 24.0)
        val diaAdjust = (hrDelta * 0.22 + riseDelta * 0.6).coerceIn(-12.0, 16.0)

        val estSys = (calibration.refSystolic + sysAdjust).roundToInt().coerceIn(75, 220)
        val estDiaRaw = (calibration.refDiastolic + diaAdjust).roundToInt().coerceIn(45, 130)
        val estDia = minOf(estDiaRaw, estSys - 15).coerceAtLeast(40)

        val validRatio = finalRr.size.toDouble() / rawRrMs.size.toDouble()
        val quality = when {
            validRatio >= 0.85 && finalRr.size >= 10 -> "신호 매우 양호"
            validRatio >= 0.65 && finalRr.size >= 6 -> "신호 양호"
            else -> "신호 보통 (재측정 권장)"
        }

        return PpgMeasurementResult(
            bpm = bpm,
            rmssdMs = rmssd,
            estimatedSystolic = estSys,
            estimatedDiastolic = estDia,
            avgRiseTimeMs = avgRiseTimeMs,
            signalQualityLabel = quality,
            calibration = calibration
        )
    }

    private fun buildFallbackResult(calibration: PpgCalibration): PpgMeasurementResult {
        val bpm = lastLiveBpm ?: calibration.refPulse
        val hrDelta = bpm - calibration.refPulse
        val estSys = (calibration.refSystolic + hrDelta * 0.3).roundToInt().coerceIn(80, 210)
        val estDia = minOf((calibration.refDiastolic + hrDelta * 0.2).roundToInt().coerceIn(45, 130), estSys - 15)
        return PpgMeasurementResult(
            bpm = bpm,
            rmssdMs = 30,
            estimatedSystolic = estSys,
            estimatedDiastolic = estDia,
            avgRiseTimeMs = 145,
            signalQualityLabel = "신호 약함 (손가락 밀착 후 재측정 권장)",
            calibration = calibration
        )
    }

    /**
     * 이동평균 기반 0.7Hz~3.5Hz 밴드패스 필터:
     * - 단기 이동평균(3샘플 ≈ 100ms, ~3.5Hz 저역통과)으로 고주파 노이즈 제거
     * - 장기 이동평균(43샘플 ≈ 1.43초, ~0.7Hz 고역통과)을 차감해 기저선 드리프트 제거
     */
    private fun bandpassFilter(input: List<Double>, sampleRateHz: Double): List<Double> {
        if (input.size < 5) return input
        val shortWin = (sampleRateHz / 10.0).roundToInt().coerceAtLeast(3) // ~3 samples (3.5Hz LPF)
        val longWin = (sampleRateHz / 0.7).roundToInt().coerceIn(15, 55)    // ~43 samples (0.7Hz HPF)

        val smoothed = movingAverage(input, shortWin)
        val baseline = movingAverage(smoothed, longWin)

        // 혈류 증가 시 투과광이 감소하므로 부호를 반전해 수축기 피크가 위로 향하도록 정렬
        return List(smoothed.size) { idx -> -(smoothed[idx] - baseline[idx]) }
    }

    private fun movingAverage(data: List<Double>, window: Int): List<Double> {
        val half = window / 2
        val n = data.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) {
            prefix[i + 1] = prefix[i] + data[i]
        }
        return List(n) { i ->
            val left = (i - half).coerceAtLeast(0)
            val right = (i + half).coerceAtMost(n - 1)
            (prefix[right + 1] - prefix[left]) / (right - left + 1)
        }
    }
}
