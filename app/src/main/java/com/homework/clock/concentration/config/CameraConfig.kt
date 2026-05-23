package com.homework.clock.concentration.config

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Size
import android.util.SizeF

/**
 * 전면 카메라의 실제 하드웨어 사양을 Camera2 API로 직접 조회.
 */
data class FrontCameraSpecs(
    val sensorSize: SizeF?,
    val maxFps: Int,
    val aperture: Float?,
    val hardwareLevel: Int,
    val maxResolution: Size?
)

/**
 * GazeAnalyzer 및 ConcentrationAnalyzer에 전달되는 분석 설정.
 * 카메라 사양에 따라 자동으로 결정됨.
 */
data class AnalysisConfig(
    val targetResolution: Size,
    val maxAnalysisFps: Int,
    val filterFcMin: Float,
    val minTrackingConfidence: Float
) {
    val minIntervalMs: Long get() = 1000L / maxAnalysisFps

    companion object {
        val DEFAULT = AnalysisConfig(
            targetResolution = Size(640, 480),
            maxAnalysisFps = 15,
            filterFcMin = 1.0f,
            minTrackingConfidence = 0.6f
        )
    }
}

object CameraSpecsDetector {

    fun detect(context: Context): FrontCameraSpecs? {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return null

        try {
            for (cameraId in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(cameraId)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)

                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)

                    val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    val maxFps = fpsRanges?.maxOfOrNull { it.upper } ?: 30

                    val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                    val aperture = apertures?.minOrNull()

                    val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                        ?: CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

                    val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val maxRes = map?.getOutputSizes(ImageFormat.JPEG)
                        ?.maxByOrNull { it.width * it.height }

                    return FrontCameraSpecs(sensorSize, maxFps, aperture, hwLevel, maxRes)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun buildConfig(specs: FrontCameraSpecs?): AnalysisConfig {
        if (specs == null) return AnalysisConfig.DEFAULT

        val sensorArea = specs.sensorSize?.let { it.width * it.height } ?: 0f
        val isLowLight = (specs.aperture ?: 2.4f) > 2.2f
        val isLegacy = specs.hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

        return AnalysisConfig(
            targetResolution = Size(640, 480),
            maxAnalysisFps = when {
                specs.maxFps <= 15 || isLegacy -> 10
                specs.maxFps <= 30 -> 15
                else -> 20
            },
            filterFcMin = when {
                sensorArea < 3.0f || isLowLight -> 0.5f
                sensorArea < 8.0f -> 1.0f
                else -> 1.5f
            },
            minTrackingConfidence = if (isLegacy) 0.7f else 0.6f
        )
    }
}
