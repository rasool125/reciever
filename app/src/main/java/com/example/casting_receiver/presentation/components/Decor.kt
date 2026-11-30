package com.example.casting_receiver.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.casting_receiver.R
import com.example.casting_receiver.presentation.theme.ReceiverColors
import com.example.casting_receiver.presentation.theme.TvDimens
import kotlin.math.max


@Composable
fun ReceiverBackground(modifier: Modifier = Modifier, animate: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "bg")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )
    val t = if (animate) drift else 0.5f
    Canvas(modifier.fillMaxSize()) {
        drawRect(ReceiverColors.Background)
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(
                listOf(ReceiverColors.Violet.copy(alpha = 0.32f), Color.Transparent),
                center = Offset(w * (0.82f + 0.04f * t), h * (0.12f + 0.05f * t)),
                radius = w * 0.55f,
            ),
            radius = w * 0.55f,
            center = Offset(w * (0.82f + 0.04f * t), h * (0.12f + 0.05f * t)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(ReceiverColors.Blue.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(w * (0.08f + 0.05f * (1 - t)), h * 0.95f),
                radius = w * 0.5f,
            ),
            radius = w * 0.5f,
            center = Offset(w * (0.08f + 0.05f * (1 - t)), h * 0.95f),
        )
        val step = 44.dp.toPx()
        val dot = 1.2.dp.toPx()
        var y = step / 2
        while (y < h) {
            var x = step / 2
            while (x < w) {
                drawCircle(Color.White.copy(alpha = 0.035f), dot, Offset(x, y))
                x += step
            }
            y += step
        }
        val origin = Offset(w * 1.02f, h * 1.05f)
        for (i in 1..5) {
            val r = max(w, h) * (0.18f * i + 0.04f * t)
            drawCircle(
                color = ReceiverColors.VioletLight.copy(alpha = 0.05f - i * 0.006f),
                radius = r,
                center = origin,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

@Composable
fun PulseRings(
    modifier: Modifier = Modifier,
    color: Color = ReceiverColors.Violet,
    ringCount: Int = 3,
    durationMs: Int = 2_400,
    content: @Composable BoxScope.() -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMs, easing = LinearEasing)),
        label = "progress",
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2
            for (i in 0 until ringCount) {
                val p = (progress + i.toFloat() / ringCount) % 1f
                drawCircle(
                    color = color.copy(alpha = (1f - p) * 0.45f),
                    radius = maxR * (0.35f + 0.65f * p),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        content()
    }
}

@Composable
fun AppLogo(size: Dp = 52.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(ReceiverColors.AccentGradient),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_cast), contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(18.dp))
        } else {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = ReceiverColors.TextPrimary)
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = remember { RoundedCornerShape(TvDimens.CardRadius) }
    Box(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ReceiverColors.SurfaceRaised.copy(alpha = 0.92f), ReceiverColors.Surface.copy(alpha = 0.92f))))
            .border(1.dp, ReceiverColors.Outline, shape),
        content = content,
    )
}
