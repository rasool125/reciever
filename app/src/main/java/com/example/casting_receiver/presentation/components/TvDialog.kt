package com.example.casting_receiver.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.casting_receiver.presentation.theme.ReceiverColors
import kotlinx.coroutines.delay

data class DialogAction(val label: String, val onClick: () -> Unit, val style: TvButtonStyle = TvButtonStyle.Secondary)


@Composable
fun TvDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: List<DialogAction>,
    message: String? = null,
    initialFocus: FocusRequester? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val firstAction = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier
                .widthIn(min = 480.dp, max = 720.dp)
                .clip(shape)
                .background(ReceiverColors.SurfaceRaised)
                .border(1.dp, ReceiverColors.Outline, shape)
                .padding(36.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = ReceiverColors.TextPrimary)
            if (message != null) Text(message, style = MaterialTheme.typography.bodyLarge, color = ReceiverColors.TextSecondary)
            content?.invoke(this)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                actions.forEachIndexed { index, action ->
                    TvButton(
                        text = action.label,
                        onClick = action.onClick,
                        style = action.style,
                        modifier = if (index == 0) Modifier.focusRequester(firstAction) else Modifier,
                    )
                }
            }
        }
        LaunchedEffect(Unit) { (initialFocus ?: firstAction).requestFocusWhenReady() }
    }
}
suspend fun FocusRequester.requestFocusWhenReady(attempts: Int = 10, intervalMs: Long = 40) {
    repeat(attempts) {
        delay(intervalMs)
        if (runCatching { requestFocus() }.isSuccess) return
    }
}
