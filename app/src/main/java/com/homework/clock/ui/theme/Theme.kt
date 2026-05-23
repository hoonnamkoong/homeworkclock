package com.homework.clock.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = AccentPeach,
    secondary = AccentGreen,
    tertiary = AccentBlue,
    background = BgPrimary,
    surface = BgCard,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onPrimary = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = AccentPeach,
    secondary = AccentGreen,
    tertiary = AccentBlue,
    background = BgPrimary,
    surface = BgCard,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onPrimary = Color.White
)

@Composable
fun HomeworkClockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // 2안 코지 글래스모피즘 라이트 테마를 기본으로 지배하게 설정
    val colorScheme = LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb() // 상태바도 크림 오프화이트로 일치
            // 라이트 테마이므로 상태표시줄 아이콘/텍스트는 어두운 색(true)으로 고정하여 최상의 시인성 제공
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = true
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
