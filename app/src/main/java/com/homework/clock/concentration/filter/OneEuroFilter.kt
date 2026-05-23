package com.homework.clock.concentration.filter

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One Euro Filter - 적응형 저역 통과 필터.
 * Casiez et al., CHI 2012 논문 기반 Kotlin 구현.
 * 공식 Java 구현체(https://github.com/casiez/OneEuroFilter)를 참조하여 포팅.
 *
 * @param freq  초기 샘플링 주파수 (Hz)
 * @param minCutoff  최소 컷오프 주파수 (작을수록 저속 지터 제거 강화, 기본 1.0)
 * @param beta  속도 계수 (클수록 고속 래그 감소, 기본 0.0)
 * @param dCutoff  미분 컷오프 주파수 (기본 1.0)
 */
class OneEuroFilter(
    private var freq: Float = 15f,
    private var minCutoff: Float = 1.0f,
    private var beta: Float = 0.007f,
    private var dCutoff: Float = 1.0f
) {
    private var xFilter = LowPassFilter(alpha(minCutoff))
    private var dxFilter = LowPassFilter(alpha(dCutoff))
    private var lastTime: Long = -1L

    private fun alpha(cutoff: Float): Float {
        val te = 1.0f / freq
        val tau = 1.0f / (2.0f * Math.PI.toFloat() * cutoff)
        return 1.0f / (1.0f + tau / te)
    }

    fun filter(value: Float, timestamp: Long): Float {
        if (lastTime != -1L && timestamp != lastTime) {
            freq = 1000.0f / (timestamp - lastTime)
        }
        lastTime = timestamp

        val dValue = if (xFilter.isInitialized()) {
            (value - xFilter.lastValue()) * freq
        } else {
            0.0f
        }

        val edValue = dxFilter.filter(dValue, alpha(dCutoff))
        val cutoff = minCutoff + beta * abs(edValue)
        return xFilter.filter(value, alpha(cutoff))
    }

    fun reset() {
        xFilter = LowPassFilter(alpha(minCutoff))
        dxFilter = LowPassFilter(alpha(dCutoff))
        lastTime = -1L
    }

    /** minCutoff 파라미터를 외부에서 조정 가능 (적응형 노이즈 대응용) */
    fun setMinCutoff(value: Float) {
        minCutoff = value
    }
}

private class LowPassFilter(private var alpha: Float) {
    private var y: Float = 0f
    private var s: Float = 0f
    private var initialized = false

    fun filter(value: Float, newAlpha: Float): Float {
        alpha = newAlpha
        return if (initialized) {
            s = alpha * value + (1.0f - alpha) * s
            s
        } else {
            s = value
            initialized = true
            value
        }
    }

    fun isInitialized() = initialized
    fun lastValue() = s
}
