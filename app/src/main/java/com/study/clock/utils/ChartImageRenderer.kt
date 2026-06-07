package com.study.clock.utils

import android.graphics.*
import java.io.ByteArrayOutputStream

object ChartImageRenderer {

    private val bgColor   = Color.parseColor("#F0EEF8")
    private val cardColor = Color.parseColor("#FFFFFF")
    private val lineColor = Color.parseColor("#5B6CF9")
    private val textDark  = Color.parseColor("#1A1025")
    private val textGray  = Color.parseColor("#9E94B0")
    private val gridColor = Color.parseColor("#E0DBF0")

    private fun scoreColor(score: Int) = when {
        score >= 80 -> Color.parseColor("#28C878")
        score >= 60 -> Color.parseColor("#FFAA00")
        else        -> Color.parseColor("#FF5050")
    }

    fun render(
        chartData: List<Int>,
        subject: String,
        score: Int,
        totalSeconds: Long,
        focusedSeconds: Long,
        absentSeconds: Long,
        widthPx: Int = 900,
        heightPx: Int = 640
    ): ByteArray {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)

        val pad         = 40f
        val headerH     = 160f
        val chartTop    = pad + headerH + 16f
        val labelB      = 44f
        val chartBottom = heightPx - pad - labelB
        val chartLeft   = pad + 44f
        val chartRight  = widthPx - pad
        val chartH      = chartBottom - chartTop
        val chartW      = chartRight - chartLeft

        // ── 헤더 카드 ───────────────────────────────────────────
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
        canvas.drawRoundRect(RectF(pad, pad, widthPx - pad, pad + headerH), 28f, 28f, cardPaint)

        // 과목명
        val subjectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textDark; textSize = 38f; typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("📚 $subject", pad + 24f, pad + 52f, subjectPaint)

        // 점수 배지 (우상단)
        val sColor = scoreColor(score)
        val scoreBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sColor }
        val scoreBgRect = RectF(widthPx - pad - 110f, pad + 16f, widthPx - pad - 6f, pad + 106f)
        canvas.drawRoundRect(scoreBgRect, 22f, 22f, scoreBgPaint)
        val scoreNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 54f; typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val scoreLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 255, 255); textSize = 20f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("$score", scoreBgRect.centerX(), pad + 76f, scoreNumPaint)
        canvas.drawText("몰입도", scoreBgRect.centerX(), pad + 100f, scoreLabelPaint)

        // 통계 박스 3개
        val totalMin     = totalSeconds / 60
        val absentMin    = absentSeconds / 60
        val endurancePct = if (totalSeconds > 0) ((focusedSeconds.toFloat() / totalSeconds) * 100).toInt() else 0
        val statItems = listOf(
            Triple("📖 공부", "${totalMin}분",       Color.parseColor("#5B6CF9")),
            Triple("✅ 착석", "${endurancePct}%",    Color.parseColor("#28C878")),
            Triple("💤 부재", "${absentMin}분",      Color.parseColor("#FF7070"))
        )
        val statBoxW = 172f
        val statBoxH = 58f
        val statY    = pad + 88f
        statItems.forEachIndexed { i, (label, value, color) ->
            val bx = pad + 24f + i * (statBoxW + 10f)
            val statBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(22, Color.red(color), Color.green(color), Color.blue(color))
            }
            canvas.drawRoundRect(RectF(bx, statY, bx + statBoxW, statY + statBoxH), 14f, 14f, statBgPaint)
            val labelP = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = textGray; textSize = 19f }
            val valueP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color; textSize = 27f; typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText(label, bx + 12f, statY + 24f, labelP)
            canvas.drawText(value, bx + 12f, statY + 50f, valueP)
        }

        // ── 점수 구간 배경 띠 ────────────────────────────────────
        val zone80 = chartBottom - 0.80f * chartH
        val zone60 = chartBottom - 0.60f * chartH
        canvas.drawRect(chartLeft, chartTop, chartRight, zone80,      Paint().apply { color = Color.argb(18, 40, 200, 120) })
        canvas.drawRect(chartLeft, zone80,   chartRight, zone60,      Paint().apply { color = Color.argb(18, 255, 170,  0) })
        canvas.drawRect(chartLeft, zone60,   chartRight, chartBottom, Paint().apply { color = Color.argb(18, 255,  80, 80) })

        // ── 격자 점선 ────────────────────────────────────────────
        val gridPaint = Paint().apply {
            color = gridColor; strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }
        val gridLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textGray; textSize = 20f; textAlign = Paint.Align.RIGHT
        }
        listOf(0f to "0", 0.6f to "60", 0.8f to "80", 1f to "100").forEach { (ratio, label) ->
            val y = chartBottom - ratio * chartH
            canvas.drawLine(chartLeft, y, chartRight, y, gridPaint)
            canvas.drawText(label, chartLeft - 8f, y + 7f, gridLabelPaint)
        }

        // ── 차트 곡선 ────────────────────────────────────────────
        if (chartData.size >= 2) {
            val n    = chartData.size
            val step = chartW / (n - 1)

            fun xOf(i: Int) = chartLeft + i * step
            fun yOf(v: Int) = chartBottom - (v.coerceIn(0, 100) / 100f) * chartH

            // 평균 점수 수평선
            val avg  = chartData.average().toFloat()
            val avgY = chartBottom - (avg.coerceIn(0f, 100f) / 100f) * chartH
            val avgLinePaint = Paint().apply {
                val c = sColor
                color = Color.argb(150, Color.red(c), Color.green(c), Color.blue(c))
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(12f, 6f), 0f)
            }
            canvas.drawLine(chartLeft, avgY, chartRight, avgY, avgLinePaint)
            val avgLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = sColor; textSize = 19f; textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("평균 ${avg.toInt()}", chartRight - 4f, avgY - 5f, avgLabelPaint)

            // 그라데이션 채움
            val areaPath = Path().apply {
                moveTo(xOf(0), chartBottom)
                lineTo(xOf(0), yOf(chartData[0]))
                for (i in 1 until n) {
                    val cpx = (xOf(i - 1) + xOf(i)) / 2f
                    cubicTo(cpx, yOf(chartData[i - 1]), cpx, yOf(chartData[i]), xOf(i), yOf(chartData[i]))
                }
                lineTo(xOf(n - 1), chartBottom); close()
            }
            val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, chartTop, 0f, chartBottom,
                    intArrayOf(Color.argb(90, 91, 108, 249), Color.TRANSPARENT),
                    null, Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(areaPath, areaPaint)

            // 곡선 본체
            val linePath = Path().apply {
                moveTo(xOf(0), yOf(chartData[0]))
                for (i in 1 until n) {
                    val cpx = (xOf(i - 1) + xOf(i)) / 2f
                    cubicTo(cpx, yOf(chartData[i - 1]), cpx, yOf(chartData[i]), xOf(i), yOf(chartData[i]))
                }
            }
            canvas.drawPath(linePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = lineColor; strokeWidth = 5f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
            })

            // 데이터 포인트 원
            val dotBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val dotFillPaint   = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor }
            val showEvery = when { n <= 10 -> 1; n <= 20 -> 2; else -> 3 }
            for (i in chartData.indices) {
                if (i == 0 || i == n - 1 || i % showEvery == 0) {
                    canvas.drawCircle(xOf(i), yOf(chartData[i]), 7.5f, dotBorderPaint)
                    canvas.drawCircle(xOf(i), yOf(chartData[i]), 4.5f, dotFillPaint)
                }
            }

            // X축 시간 레이블
            val totalStudySec    = n * 30
            val labelIntervalMin = when {
                totalStudySec <= 20 * 60 ->  5
                totalStudySec <= 45 * 60 -> 10
                totalStudySec <= 90 * 60 -> 15
                else                     -> 20
            }
            val labelIntervalPts = labelIntervalMin * 60 / 30
            val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textGray; textSize = 22f; textAlign = Paint.Align.CENTER
            }
            val tickPaint = Paint().apply { color = gridColor; strokeWidth = 2f }
            chartData.indices
                .filter { it == 0 || it % labelIntervalPts == 0 || it == n - 1 }
                .forEach { i ->
                    canvas.drawLine(xOf(i), chartBottom, xOf(i), chartBottom + 8f, tickPaint)
                    canvas.drawText("${(i * 30) / 60}분", xOf(i), chartBottom + 34f, xLabelPaint)
                }
        } else {
            val noDataPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textGray; textSize = 28f; textAlign = Paint.Align.CENTER
            }
            canvas.drawText("집중도 데이터 없음", widthPx / 2f, (chartTop + chartBottom) / 2f, noDataPaint)
        }

        // 차트 외곽 테두리
        canvas.drawRect(chartLeft, chartTop, chartRight, chartBottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor; strokeWidth = 1.5f; style = Paint.Style.STROKE
        })

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
