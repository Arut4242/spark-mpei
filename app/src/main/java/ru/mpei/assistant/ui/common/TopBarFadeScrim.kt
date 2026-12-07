package ru.mpei.assistant.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp

/**
 * Полупрозрачный верхний вертикальный градиент-затухание под плавающей шапкой.
 * Зеркалит нижнее затухание в Navigation.kt и не перехватывает касания/прокрутку.
 */
@Composable
fun TopBarFadeScrim(
    height: Dp,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to bg.copy(alpha = 0.76f),
                        0.15f to bg.copy(alpha = 0.60f),
                        0.40f to bg.copy(alpha = 0.36f),
                        0.70f to bg.copy(alpha = 0.12f),
                        1.00f to bg.copy(alpha = 0.00f)
                    )
                )
            )
    )
}
