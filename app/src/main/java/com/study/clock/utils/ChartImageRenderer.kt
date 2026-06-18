package com.study.clock.utils

import android.graphics.*
import java.io.ByteArrayOutputStream

/**
 * 인앱 ConcentrationChart 컴포저블과 동일한 시각 스타일로 세션 차트를 JPEG로 렌더링한다.
 * 배경/선/닷/텍스트 색상은 Color.kt 테마 값 그대로 사용.
 */
object ChartImageRenderer {

    // Color.kt 테마 색상
    private val BG_PRIMARY    = Color.parseColor("#FBF8FF")   // BgPrimary
    private val BG_CARD       = Color.parseColor("#FFFFFF")   // BgCard
    private val ACCENT_GREEN  = Color.parseColor("#A8E6CF")   // AccentGreen
    private val TEXT_PRIMARY  = Color.parseColor("#4A405A")   // TextPrimary
    private val TEXT_SECONDARY = Color.parseColor("#8D82A0")  // TextSecondary
    private val GRID_COLOR    = Color.parseColor("#E2DDD7")   // ConcentrationChart 격자선
    private val AXIS_TEXT     = Color.parseColor("#7A7067")   // ConcentrationChart 축 텍스트
    private val ABSENT_BAND   = Color.argb(55, 255, 120, 140) // 부재 구간 핑크 밴드

    fun render(
        chartData: List<Int>,
        subject: String,
        score: Int,
        totalSeconds: Long,
        focusedSeconds: Long,
        absentSeconds: Long,
        widthPx: Int = 900,
        heightPx: Int = 560
    ): ByteArray {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(BG_PRIMARY)

        val pad = 24f
        val headerH = 110f
        val chartCardTop = pad + headerH + 12f
        val chartCardBottom = heightPx - pad
        val chartCardLeft = pad
        val chartCardRight = widthPx - pad

        // ── 헤더 영역 ─────────────────────────────────────────────
        drawHeader(canvas, subject, score, totalSeconds, focusedSeconds, absentSeconds,
            pad, widthPx.toFloat())

        // ── 차트 카드 배경 ─────────────────────────────────────────
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BG_CARD }
        canvas.drawRoundRect(
            RectF(chartCardLeft, chartCardTop, chartCardRight, chartCardBottom),
            20f, 20f, cardPaint
        )

        // ── 차트 영역 (ConcentrationChart와 동일한 패딩) ────────────
        val innerPad = 16f
        val yLabelW = 40f
        val xAxisH = 36f
        val cLeft   = chartCardLeft + innerPad + yLabelW
        val cRight  = chartCardRight - innerPad
        val cTop    = chartCardTop + innerPad
        val cBottom = chartCardBottom - innerPad - xAxisH
        val cWidth  = cRight - cLeft
        val cHeight = cBottom - cTop

        drawChartArea(canvas, chartData, cLeft, cTop, cRight, cBottom, cWidth, cHeight)

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun drawHeader(
        canvas: Canvas, subject: String, score: Int,
        totalSeconds: Long, focusedSeconds: Long, absentSeconds: Long,
        pad: Float, width: Float
    ) {
        val totalMin   = totalSeconds / 60
        val absentMin  = absentSeconds / 60
        val seatingMin = ((totalSeconds - absentSeconds).coerceAtLeast(0L)) / 60

        // 과목명
        val subjectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY; textSize = 36f; typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("📚 $subject", pad + 8f, pad + 44f, subjectPaint)

        // 점수 배지
        val scoreColor = when {
            score >= 80 -> Color.parseColor("#5DCFB2")
            score >= 60 -> Color.parseColor("#FFAA44")
            else        -> Color.parseColor("#FF8099")
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scoreColor }
        val bRect = RectF(width - pad - 100f, pad + 4f, width - pad, pad + 90f)
        canvas.drawRoundRect(bRect, 18f, 18f, badgePaint)
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 46f; typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 255, 255); textSize = 18f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("$score", bRect.centerX(), pad + 60f, numPaint)
        canvas.drawText("몰입도", bRect.centerX(), pad + 82f, lblPaint)

        // 통계 3개
        val stats = listOf(
            Triple("⏱ ${totalMin}분", "공부", Color.parseColor("#A8E6CF")),
            Triple("✅ ${seatingMin}분", "착석", Color.parseColor("#B4D4FF")),
            Triple("🚶 ${absentMin}분", "부재", Color.parseColor("#FFC6D3"))
        )
        val statW = 155f; val statH = 44f; val statY = pad + 56f
        stats.forEachIndexed { i, (value, label, color) ->
            val bx = pad + 8f + i * (statW + 8f)
            canvas.drawRoundRect(
                RectF(bx, statY, bx + statW, statY + statH),
                10f, 10f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = Color.argb(40, Color.red(color), Color.green(color), Color.blue(color))
                }
            )
            canvas.drawText(value,   bx + 10f, statY + 18f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = TEXT_PRIMARY; textSize = 20f; typeface = Typeface.DEFAULT_BOLD })
            canvas.drawText(label, bx + 10f, statY + 36f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = TEXT_SECONDARY; textSize = 16f })
        }
    }

    private fun drawChartArea(
        canvas: Canvas, chartData: List<Int>,
        cLeft: Float, cTop: Float, cRight: Float, cBottom: Float,
        cWidth: Float, cHeight: Float
    ) {
        // Y축 격자 & 레이블 (0, 50, 100) — ConcentrationChart와 동일
        listOf(0f to "0", 0.5f to "50", 1f to "100").forEach { (ratio, label) ->
            val y = cBottom - ratio * cHeight
            canvas.drawLine(cLeft, y, cRight, y,
                Paint().apply { color = GRID_COLOR; strokeWidth = 1.5f })
            canvas.drawText(label, cLeft - 8f, y + 8f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AXIS_TEXT; textSize = 22f; textAlign = Paint.Align.RIGHT
                })
        }

        if (chartData.size < 2) {
            canvas.drawText("집중도 데이터 없음",
                cLeft + cWidth / 2f, cTop + cHeight / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = TEXT_SECONDARY; textSize = 26f; textAlign = Paint.Align.CENTER
                })
            return
        }

        val n    = chartData.size
        val step = cWidth / (n - 1).coerceAtLeast(1)

        fun xOf(i: Int) = cLeft + i * step
        fun yOf(v: Int) = cBottom - (v.coerceIn(0, 100) / 100f) * cHeight

        data class Pt(val x: Float, val y: Float)
        // -1(부재) 슬롯은 null로 표시
        val coords: List<Pt?> = List(n) { i ->
            if (chartData[i] < 0) null else Pt(xOf(i), yOf(chartData[i]))
        }

        // ── 그라데이션 채움 (부재 구간도 연결해 아래쪽 채움 유지) ────────────
        val areaPath = Path()
        var areaStarted = false
        var lastValidPt: Pt? = null
        for (i in 0 until n) {
            val curr = coords[i] ?: continue
            if (!areaStarted) {
                areaPath.moveTo(curr.x, cBottom)
                areaPath.lineTo(curr.x, curr.y)
                areaStarted = true
            } else {
                val prev = lastValidPt!!
                val cpX = prev.x + (curr.x - prev.x) / 2f
                areaPath.cubicTo(cpX, prev.y, cpX, curr.y, curr.x, curr.y)
            }
            lastValidPt = curr
        }
        if (areaStarted && lastValidPt != null) {
            areaPath.lineTo(lastValidPt!!.x, cBottom)
            areaPath.close()
        }
        val areaShader = LinearGradient(
            0f, cTop, 0f, cBottom,
            intArrayOf(Color.argb(80, 168, 230, 207), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(areaPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = areaShader })

        // ── 부재 구간 핑크 밴드 (area 위, 선 아래에 그림) ───────────────────
        val absentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ABSENT_BAND }
        for (i in 0 until n) {
            if (chartData[i] >= 0) continue
            val bandLeft  = if (i == 0)     cLeft  else xOf(i) - step / 2f
            val bandRight = if (i == n - 1) cRight else xOf(i) + step / 2f
            canvas.drawRect(bandLeft, cTop, bandRight, cBottom, absentPaint)
        }
        // 부재 구간 상단 레이블
        val absentLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 200, 60, 80); textSize = 18f; textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        var i = 0
        while (i < n) {
            if (chartData[i] >= 0) { i++; continue }
            val start = i
            while (i < n && chartData[i] < 0) i++
            val end = i - 1
            val bandCx = (xOf(start) + xOf(end)) / 2f
            canvas.drawText("부재", bandCx, cTop + 20f, absentLabelPaint)
        }

        // ── 곡선 본체 (부재 구간에서 끊김) ─────────────────────────────────
        val linePath = Path()
        var prevPt: Pt? = null
        for (j in 0 until n) {
            val curr = coords[j]
            if (curr == null) { prevPt = null; continue }
            if (prevPt == null) {
                linePath.moveTo(curr.x, curr.y)
            } else {
                val cpX = prevPt.x + (curr.x - prevPt.x) / 2f
                linePath.cubicTo(cpX, prevPt.y, cpX, curr.y, curr.x, curr.y)
            }
            prevPt = curr
        }
        canvas.drawPath(linePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT_GREEN; strokeWidth = 5f
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        })

        // ── 데이터 포인트 (부재 슬롯 건너뜀) ───────────────────────────────
        val showEvery = when { n <= 10 -> 1; n <= 20 -> 2; else -> 3 }
        for (k in chartData.indices) {
            if (chartData[k] < 0) continue
            if (k != 0 && k != n - 1 && k % showEvery != 0) continue
            val pt = coords[k] ?: continue
            canvas.drawCircle(pt.x, pt.y, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(64, 168, 230, 207)
            })
            canvas.drawCircle(pt.x, pt.y, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ACCENT_GREEN
            })
            canvas.drawText("${chartData[k]}", pt.x, pt.y - 18f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = TEXT_PRIMARY; textSize = 22f
                    typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
                })
        }

        // ── X축 시간 레이블 ──────────────────────────────────────────────
        val labelInterval = (n / 5).coerceAtLeast(1)
        val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AXIS_TEXT; textSize = 22f; textAlign = Paint.Align.CENTER
        }
        for (k in chartData.indices) {
            val isFirst    = k == 0
            val isLast     = k == n - 1
            val isInterval = k % labelInterval == 0
            if (!isFirst && !isInterval && !isLast) continue
            // 마지막 레이블이 바로 앞 구간 레이블과 너무 가까우면 겹침 방지
            if (isLast && !isFirst && !isInterval) {
                val prevIntervalK = (k / labelInterval) * labelInterval
                if (k - prevIntervalK <= labelInterval / 2) continue
            }
            canvas.drawText("${(k * 30) / 60}분", xOf(k), cBottom + 28f, xLabelPaint)
        }
    }
}
