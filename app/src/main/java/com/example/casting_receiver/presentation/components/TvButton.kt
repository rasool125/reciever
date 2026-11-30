package com.example.casting_receiver.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.casting_receiver.presentation.theme.ReceiverColors
import com.example.casting_receiver.presentation.theme.TvDimens

enum class TvButtonStyle { Primary, Secondary, Danger }

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    style: TvButtonStyle = TvButtonStyle.Secondary,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) TvDimens.FOCUS_SCALE else 1f, label = "scale")
    val shape = RoundedCornerShape(TvDimens.ButtonRadius)
    val background: Brush = when {
        focused && style == TvButtonStyle.Danger -> Brush.linearGradient(listOf(ReceiverColors.Error, Color(0xFFDC2626)))
        focused -> ReceiverColors.AccentGradient
        style == TvButtonStyle.Primary -> Brush.linearGradient(listOf(ReceiverColors.Violet.copy(alpha = 0.35f), ReceiverColors.Blue.copy(alpha = 0.35f)))
        else -> Brush.linearGradient(listOf(ReceiverColors.SurfaceRaised, ReceiverColors.SurfaceRaised))
    }
    val contentColor = if (enabled) Color.White else ReceiverColors.TextTertiary
    Row(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(background)
            .border(BorderStroke(TvDimens.FocusBorder, if (focused) Color.White.copy(alpha = 0.9f) else ReceiverColors.Outline), shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = contentColor, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = contentColor)
    }
}

@Composable
fun TvIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    emphasized: Boolean = false,
    shape: Shape = CircleShape,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, label = "scale")
    val bg by animateColorAsState(
        when {
            focused -> Color.White
            emphasized -> ReceiverColors.Violet
            else -> Color.White.copy(alpha = 0.12f)
        },
        label = "bg",
    )
    val tint = when {
        !enabled -> ReceiverColors.TextTertiary
        focused -> Color.Black
        else -> Color.White
    }
    Box(
        modifier = modifier
            .scale(scale)
            .size(size)
            .clip(shape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}
