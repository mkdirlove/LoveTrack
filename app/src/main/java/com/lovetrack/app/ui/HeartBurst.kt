package com.lovetrack.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

private val HEART_COLORS = listOf(
    Color(0xFFE91E63),
    Color(0xFFFF4D8D),
    Color(0xFFFF8FAB),
    Color(0xFFC2185B),
    Color(0xFFFF6F91),
    Color(0xFFF06292),
)

/**
 * Hearts that float up and fade out each time [tick] changes (ignores the initial 0).
 * Sits over the map and never intercepts touches.
 */
@Composable
fun HeartBurst(tick: Int, modifier: Modifier = Modifier) {
    val progress = remember { List(HEART_COLORS.size) { Animatable(0f) } }

    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        coroutineScope {
            progress.forEachIndexed { i, anim ->
                launch {
                    delay(i * 90L)
                    anim.snapTo(0f)
                    anim.animateTo(1f, tween(durationMillis = 1600, easing = LinearOutSlowInEasing))
                }
            }
        }
    }

    Box(modifier = modifier.size(260.dp), contentAlignment = Alignment.BottomCenter) {
        progress.forEachIndexed { i, anim ->
            val p = anim.value
            if (p > 0f && p < 1f) {
                val sway = sin(p * 6.0 + i) * 18.0
                Text(
                    text = "♥",
                    fontSize = (28 + 18 * sin(p * Math.PI)).sp,
                    color = HEART_COLORS[i],
                    modifier = Modifier
                        .offset(
                            x = ((i - HEART_COLORS.size / 2) * 26 + sway).dp,
                            y = (-(p * 220)).dp,
                        )
                        .graphicsLayer { alpha = (1f - p).toFloat().coerceIn(0f, 1f) },
                )
            }
        }
    }
}
