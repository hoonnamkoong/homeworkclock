package com.study.clock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.study.clock.ui.theme.AccentGreen
import com.study.clock.ui.theme.BgCardElevated
import com.study.clock.ui.theme.TextSecondary

@Composable
fun HcChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedColor: Color = AccentGreen
) {
    val backgroundColor = if (selected) selectedColor.copy(alpha = 0.15f) else BgCardElevated
    val borderWidth = if (selected) 2.dp else 1.dp
    val borderColor = if (selected) selectedColor else BgCardElevated
    val textColor = if (selected) selectedColor else TextSecondary
    val textWeight = if (selected) FontWeight.Bold else FontWeight.Medium
    val elevation = if (selected) 4.dp else 0.dp

    Box(
        modifier = modifier
            .shadow(elevation = elevation, shape = RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = textWeight,
            lineHeight = 20.sp
        )
    }
}
