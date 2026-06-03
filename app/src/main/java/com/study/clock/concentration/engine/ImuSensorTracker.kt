package com.study.clock.concentration.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

class ImuSensorTracker(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var isRegistered = false

    // 움직임 판단용
    private var lastAccelNorm = SensorManager.GRAVITY_EARTH
    private var motionSum = 0f
    
    // 기기 각도 (Pitch, Roll) — 센서 스레드에서 쓰고 분석 스레드에서 읽으므로 @Volatile
    @Volatile var devicePitch = 0f
        private set
    @Volatile var deviceRoll = 0f
        private set

    // 움직임이 심하면 ABSENT 판별 — 크로스 스레드 가시성 보장
    @Volatile var isMoving = false
        private set

    fun start() {
        if (!isRegistered) {
            accelerometer?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            gyroscope?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            isRegistered = true
        }
    }

    fun stop() {
        if (isRegistered) {
            sensorManager.unregisterListener(this)
            isRegistered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]

                // 기울기(Pitch, Roll) 계산 (단위: Degree)
                devicePitch = Math.toDegrees(atan2(ay.toDouble(), sqrt((ax * ax + az * az).toDouble()))).toFloat()
                deviceRoll = Math.toDegrees(atan2(-ax.toDouble(), az.toDouble())).toFloat()

                // 움직임 감지 (흔들림)
                val norm = sqrt(ax * ax + ay * ay + az * az)
                val delta = abs(norm - lastAccelNorm)
                
                // 단순 Moving Average 필터로 모션 누적
                motionSum = motionSum * 0.9f + delta * 0.1f
                isMoving = motionSum > 1.5f // 임계값(조정 가능)

                lastAccelNorm = norm
            }
            Sensor.TYPE_GYROSCOPE -> {
                // 자이로스코프 데이터는 필요에 따라 칼만 필터 예측 모델 등 고차원 보정에 사용
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }
}
