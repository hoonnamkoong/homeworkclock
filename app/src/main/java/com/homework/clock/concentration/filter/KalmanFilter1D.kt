package com.homework.clock.concentration.filter

class KalmanFilter1D(
    private var processNoise: Float = 1e-4f, // 모델 내부 변화 속도
    private var measurementNoise: Float = 1e-2f // 측정 노이즈 (클수록 과거 데이터 신뢰)
) {
    var stateEstimate = 0f
        private set
    private var estimateError = 1.0f

    fun update(measurement: Float): Float {
        // Prediction step
        val predictedEstimate = stateEstimate
        val predictedError = estimateError + processNoise

        // Update step
        val kalmanGain = predictedError / (predictedError + measurementNoise)
        stateEstimate = predictedEstimate + kalmanGain * (measurement - predictedEstimate)
        estimateError = (1 - kalmanGain) * predictedError

        return stateEstimate
    }

    fun reset(initialState: Float = 0f) {
        stateEstimate = initialState
        estimateError = 1.0f
    }
}
